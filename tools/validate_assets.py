"""Fail CI on broken manifests, geometry timing or unresolvable word cells."""
import json
import math
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def units(kana):
    i = 0
    while i < len(kana):
        start = i
        i += 1
        if i < len(kana) and kana[i] in "ゃゅょャュョぁぃぅぇぉァィゥェォ":
            i += 1
        yield kana[start:i]


def validate(script):
    root = ASSETS / script
    files = read(root / "index.json")["characters"]
    assert files and len(set(files)) == len(files), script
    on_disk = {p.stem for p in root.glob("*.json")} - {"index", "vocabulary"}
    assert on_disk == set(files), (script, on_disk ^ set(files))
    glyphs = set()
    for name in files:
        entry = read(root / (name + ".json"))
        glyph = entry["character"]
        assert glyph and glyph not in glyphs and entry["romaji"], name
        glyphs.add(glyph)
        paths, animations = entry["strokes"], entry["strokeAnimations"]
        assert paths and len(paths) == len(animations), name
        for index, animation in enumerate(animations, 1):
            points = animation["points"]
            assert animation["order"] == index and points, (name, index)
            assert points[0]["time"] == 0, (name, index)
            previous = -1
            for point in points:
                assert math.isfinite(point["x"]) and math.isfinite(point["y"]), name
                assert isinstance(point["time"], int) and point["time"] > previous, name
                previous = point["time"]

    words = read(root / "vocabulary.json")["words"]
    assert words, script
    for word in words:
        assert word["meaning"] and word["kana"], word
        missing = set(units(word["kana"])) - glyphs
        assert not missing, (script, word["kana"], missing)
    print(f"{script} checked {len(files)} characters and {len(words)} words")


if __name__ == "__main__":
    for directory in ("hiragana", "katakana"):
        validate(directory)
