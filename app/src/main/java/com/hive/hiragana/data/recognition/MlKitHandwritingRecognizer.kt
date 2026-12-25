package com.hive.hiragana.data.recognition

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.hive.hiragana.domain.repository.HandwritingRecognizer
import com.hive.hiragana.domain.repository.RecognizerStrokePoint
import com.hive.hiragana.domain.scoring.KanaLookalikes
import com.hive.hiragana.domain.scoring.RecognitionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "HiraganaRecognizer"
private const val JAPANESE_TAG = "ja"

/**
 * [HandwritingRecognizer] backed by ML Kit Digital Ink Recognition.
 *
 * The Japanese model is downloaded on demand (a few MB, offline once
 * cached). Until it's ready — or if anything fails — [recognize] returns
 * [RecognitionResult.UNAVAILABLE] and kicks off the download in the
 * background, so the quality score degrades gracefully to geometry-only and
 * recognition simply starts working on a later attempt. Nothing here blocks
 * on the network in a way the caller can't tolerate.
 */
class MlKitHandwritingRecognizer : HandwritingRecognizer {

    private val modelManager = RemoteModelManager.getInstance()
    private val model: DigitalInkRecognitionModel? = runCatching {
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(JAPANESE_TAG)
            ?: return@runCatching null
        DigitalInkRecognitionModel.builder(id).build()
    }.getOrNull()

    private val recognizer: DigitalInkRecognizer? = model?.let {
        runCatching {
            DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(it).build())
        }.getOrNull()
    }

    private val availability = ModelAvailability(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        android.os.SystemClock::elapsedRealtime,
    )

    override suspend fun recognize(
        strokes: List<List<RecognizerStrokePoint>>,
        target: String,
    ): RecognitionResult {
        val recognizer = recognizer ?: return RecognitionResult.UNAVAILABLE
        if (!ensureModel()) return RecognitionResult.UNAVAILABLE

        val ink = buildInk(strokes) ?: return RecognitionResult.UNAVAILABLE
        return runCatching {
            val result = recognizer.recognize(ink).await()
            val candidates = result.candidates.map { it.text }
            // Shape-twin tolerant match: a lone small kana (ぁ, っ …) is
            // pixel-identical to its regular twin, so ML Kit inevitably
            // top-ranks the regular form — that must still count as
            // recognized or the legibility cap fires on every small-kana
            // attempt (see KanaLookalikes).
            val rank = candidates
                .indexOfFirst { KanaLookalikes.matches(it, target) }
                .takeIf { it >= 0 }
            RecognitionResult(
                recognized = rank == 0,
                rank = rank,
                topCandidate = candidates.firstOrNull(),
            )
        }.getOrElse {
            if (it is CancellationException) throw it
            Log.w(TAG, "Recognition failed", it)
            RecognitionResult.UNAVAILABLE
        }
    }

    /**
     * Concurrent grades share the model check and download. A grade that
     * times out keeps its geometry score while the download continues.
     */
    private suspend fun ensureModel(): Boolean {
        val model = model ?: return false
        return availability.ensure {
            if (!modelManager.isModelDownloaded(model).await()) {
                modelManager.download(model, DownloadConditions.Builder().build()).await()
            }
        }
    }

    private fun buildInk(strokes: List<List<RecognizerStrokePoint>>): Ink? {
        val nonEmpty = strokes.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return null
        // ML Kit uses timestamps for temporal features; make them relative to
        // the first point so absolute since-boot values don't skew anything.
        val t0 = nonEmpty.first().first().t
        val inkBuilder = Ink.builder()
        for (stroke in nonEmpty) {
            val strokeBuilder = Ink.Stroke.builder()
            for (p in stroke) {
                strokeBuilder.addPoint(Ink.Point.create(p.x, p.y, (p.t - t0).coerceAtLeast(0L)))
            }
            inkBuilder.addStroke(strokeBuilder.build())
        }
        return inkBuilder.build()
    }
}

/** Bridges a Play Services [Task] to a coroutine without pulling in kotlinx-coroutines-play-services. */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}

/** The app owns the download. Timing out one answer only cancels its wait. */
internal class ModelAvailability(
    private val scope: CoroutineScope,
    private val elapsed: () -> Long,
) {
    private val lock = Mutex()
    private var request: Deferred<Boolean>? = null
    @Volatile private var retryAt = 0L

    suspend fun ensure(load: suspend () -> Unit): Boolean {
        val shared = lock.withLock {
            val previous = request
            if (previous != null && !previous.isCompleted) return@withLock previous
            if (elapsed() < retryAt) return false
            if (previous != null && retryAt == 0L && !previous.isCancelled) return@withLock previous
            scope.async {
                try {
                    load()
                    retryAt = 0L
                    true
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    retryAt = elapsed() + 30_000L
                    Log.w(TAG, "Model unavailable, backing off for 30 seconds", e)
                    false
                }
            }.also { request = it }
        }
        return shared.await()
    }
}
