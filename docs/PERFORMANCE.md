# Local performance checks

These Android 16 emulator measurements isolate work affected by the review.
They do not measure release startup, frame latency or time to visible scores.

## Score refresh

A Pixel 7 emulator ran an in-memory Android SQLite probe over 249 keys with
evenly distributed history. Each sample committed one new score and read the
summary cursor. The indexed version also recomputed the changed key inside
the transaction. Each case used five warmups followed by 30 timed samples.
Times are milliseconds, including cursor filling and excluding Room and UI.

| Prior rows | Full median | Full p95 | Indexed median | Indexed p95 |
| ---: | ---: | ---: | ---: | ---: |
| 0 | 1.00 | 4.02 | 1.65 | 4.94 |
| 10,000 | 16.26 | 49.30 | 2.10 | 19.95 |
| 100,000 | 228.32 | 376.42 | 2.85 | 24.67 |

The extra write costs time for short histories. A heavily practised key also
requires more work than a uniformly sampled key. The Room tests check actual
summary parity after concurrent submissions, score reductions and reopening.

## Drawing and grading

On a Galaxy S26 Ultra emulator with a debug APK, 21 synthetic strokes after
three warmups each supplied 240 pressure samples in single-point updates.
Reading the active path on every update took 288 ms median and 400 ms p95
per stroke with about 2.88 MB allocated. Reading every fourth update took
64 ms median and 79 ms p95 with about 0.67 MB allocated. The process-wide ART
allocation counter includes background work. Actual frame pacing determines
how many previews are built. The ten-stroke geometry probe took 10.5 ms median
and 22.2 ms p95, motivating off-main scoring.

## Asset loading

In five alternating warm reads of all 249 characters on the same Galaxy
emulator, median parse time was 555 ms for individual files and 53 ms for
generated catalogs. This excludes vocabulary and defers frame creation.

## Release verification

On a physical phone using the same build settings before and after each
change, collect median and p95 time to first frame, usable Library, initial
feedback and refreshed scores. Capture frame times and allocations during
long strokes on dense sheets. Repeat with empty, 10k and 100k histories and
with recognition ready and unavailable. Check pressure and palm rejection
with a physical pen.
