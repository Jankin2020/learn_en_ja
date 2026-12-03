"""
Regenerates the app's built-in offline voice clips with Microsoft Azure neural TTS
(same manifest and file names as gen_voice.py, so the app needs no code change).

  manifest.json : [{key, lang, text, synth, kind}]   (key = md5(lang + "|" + text), same as AudioBank.key)
  output        : <outdir>/<key>.mp3  (mono 24 kHz, 48 kbps, straight from Azure - no ffmpeg needed)

Japanese readings: the kanji text is sent as-is so Azure picks natural pitch accent; a ruby word {漢字|かな}
gets <sub alias="かな"> only when OpenJTalk would read it differently (same rule as gen_voice.py).

Setup (Windows or Linux):  pip install pyopenjtalk-plus      (Windows has prebuilt wheels)
Key:    set env AZURE_SPEECH_KEY (and optionally AZURE_SPEECH_REGION, default japaneast);
        if it is missing the script asks for it without echoing.
Usage:
  python gen_voice_azure.py manifest.json out_dir              # everything still missing in out_dir (resumable)
  python gen_voice_azure.py manifest.json out_dir --sample     # 3 clips per (lang, kind) + sample.txt, to listen first
  python gen_voice_azure.py manifest.json out_dir --dry        # print the Japanese SSML that uses <sub>, no requests
Options: --interval 3.1   seconds between requests (free F0 tier allows 20 requests / 60 s; use 0 on S0)
         --ja ja-JP-NanamiNeural  --en en-US-AvaMultilingualNeural
"""
import argparse, getpass, json, os, re, sys, time, urllib.error, urllib.request
from xml.sax.saxutils import escape

import pyopenjtalk


def kata(s):
    return "".join(chr(ord(c) + 0x60) if 0x3041 <= ord(c) <= 0x3096 else c for c in s)


VOWEL = {}
for row, v in [("アカサタナハマヤラワガザダバパャァ", "a"), ("イキシチニヒミリギジヂビピィ", "i"), ("ウクスツヌフムユルグズヅブプュゥ", "u"),
               ("エケセテネヘメレゲゼデベペェ", "e"), ("オコソトノホモヨロヲゴゾドボポョォ", "o")]:
    for ch in row:
        VOWEL[ch] = v


def pron(s):
    """Normalise a katakana reading to pronunciation form (long vowels as ー) so it can be compared with OpenJTalk."""
    s = kata(s).replace("ヅ", "ズ").replace("ヂ", "ジ").replace("ヲ", "オ")
    out = []
    for ch in s:
        prev = VOWEL.get(out[-1]) if out else None
        if prev and ((ch == "ウ" and prev in "ou") or (ch == "イ" and prev == "e") or VOWEL.get(ch) == prev and ch in "アイウエオ"):
            out.append("ー")
        else:
            out.append(ch)
    return "".join(out)


def reads_as(surface, reading):
    try:
        oj = pyopenjtalk.g2p(surface, kana=True)
    except Exception:
        oj = ""
    # particles は/へ are spelled ハ/ヘ in the ruby but pronounced ワ/エ by OpenJTalk
    same = lambda r: pron(r).replace("ワ", "ハ").replace("エ", "ヘ")
    return same(oj) == same(reading)


def hira(s):
    return "".join(chr(ord(c) - 0x60) if 0x30A1 <= ord(c) <= 0x30F6 else c for c in s)


def ja_body(x):
    """SSML body for a Japanese item; second value says whether any <sub> was needed."""
    if x["kind"] == "word" and x["synth"] != x["text"]:
        # synth is the plain reading of a ruby word (e.g. text 目が, synth めが)
        if reads_as(x["text"], x["synth"]):
            return escape(x["text"]), False
        return '<sub alias="%s">%s</sub>' % (escape(hira(x["synth"])), escape(x["text"])), True
    if x["kind"] == "kana":
        return escape(x["text"]), False
    s = x["synth"]
    ruby = r"\{([^|}]*)\|([^}]*)\}"
    # whole sentence already read the intended way -> send the plain kanji text
    if reads_as(re.sub(ruby, r"\1", s), re.sub(ruby, r"\2", s)):
        return escape(x["text"]), False
    used = False
    parts, last = [], 0
    for m in re.finditer(ruby, s):
        surface, reading = m.group(1), m.group(2)
        # judge the word together with its okurigana (飲|の + んで), otherwise a lone kanji reads as its on'yomi
        tail = re.match(r"[ぁ-ゖー]*", s[m.end():]).group(0)
        parts.append(escape(s[last:m.start()]))
        if reads_as(surface + tail, reading + tail):
            parts.append(escape(surface))
        else:
            used = True
            parts.append('<sub alias="%s">%s</sub>' % (escape(hira(reading)), escape(surface)))
        last = m.end()
    parts.append(escape(s[last:]))
    return "".join(parts), used


def ssml(x, voices):
    if x["lang"] == "ja":
        body, _ = ja_body(x)
        lang = "ja-JP"
    else:
        # multilingual voices (Ava/Andrew...) guess the language per request: a lone "a" / "i" / "me"
        # comes out Spanish or Italian unless the language is pinned; the lone word "i" is the pronoun I
        # and a lone "a" gets its weak form /ə/ (sounds like a grunt), so pin the citation form /eɪ/
        text = "I" if x["synth"] == "i" else x["synth"]
        inner = "<phoneme alphabet='ipa' ph='eɪ'>a</phoneme>" if text == "a" else escape(text)
        body, lang = "<lang xml:lang='en-US'>%s</lang>" % inner, "en-US"
    voice = voices[x["lang"]]
    return ("<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='%s'>"
            "<voice name='%s'>%s<break time='120ms'/></voice></speak>" % (lang, voice, body))


def synth(url, key, xml):
    req = urllib.request.Request(url, data=xml.encode("utf-8"), method="POST", headers={
        "Ocp-Apim-Subscription-Key": key,
        "Content-Type": "application/ssml+xml",
        "X-Microsoft-OutputFormat": "audio-24khz-48kbitrate-mono-mp3",
        "User-Agent": "VoxCoach-voicegen",
    })
    for attempt in range(6):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                data = r.read()
                if not data:
                    raise RuntimeError("empty audio")
                return data
        except urllib.error.HTTPError as e:
            if e.code == 429 or e.code >= 500:
                wait = float(e.headers.get("Retry-After") or 0) or min(60, 5 * (attempt + 1))
                print("  HTTP %d, waiting %ds" % (e.code, wait), flush=True)
                time.sleep(wait)
                continue
            detail = e.read().decode("utf-8", "replace")[:200]
            hint = " (key/region mismatch?)" if e.code == 401 else " (bad SSML or voice name?)" if e.code == 400 else ""
            raise RuntimeError("HTTP %d%s %s" % (e.code, hint, detail))
        except urllib.error.URLError as e:
            print("  network error %s, retrying" % e.reason, flush=True)
            time.sleep(5 * (attempt + 1))
    raise RuntimeError("gave up after retries")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("manifest")
    ap.add_argument("outdir")
    ap.add_argument("--sample", action="store_true")
    ap.add_argument("--dry", action="store_true")
    ap.add_argument("--interval", type=float, default=3.1)
    ap.add_argument("--ja", default="ja-JP-NanamiNeural")
    ap.add_argument("--en", default="en-US-AvaMultilingualNeural")
    a = ap.parse_args()
    voices = {"ja": a.ja, "en": a.en}
    items = json.load(open(a.manifest, encoding="utf-8"))

    if a.dry:
        n = 0
        for x in items:
            if x["lang"] == "ja":
                body, used = ja_body(x)
                if used:
                    n += 1
                    print(x["kind"], x["text"], "=>", body)
        print("items using <sub>:", n)
        return

    if a.sample:
        # a few of each kind, plus the clips most likely to come out wrong (lone kana, ambiguous readings)
        tricky = {"ん", "は", "へ", "を", "ぢ", "づ", "a", "i", "me", "be", "is", "to", "八百"}
        picked, seen = [x for x in items if x["text"] in tricky or (x["lang"] == "ja" and ja_body(x)[1])], {}
        for x in items:
            k = (x["lang"], x["kind"])
            if x not in picked and seen.get(k, 0) < 3:
                seen[k] = seen.get(k, 0) + 1
                picked.append(x)
        items = picked

    os.makedirs(a.outdir, exist_ok=True)
    todo = [x for x in items if not os.path.exists(os.path.join(a.outdir, x["key"] + ".mp3"))]
    print("total", len(items), "todo", len(todo), "chars", sum(len(x["text"]) for x in todo), flush=True)
    if a.sample:
        with open(os.path.join(a.outdir, "sample.txt"), "w", encoding="utf-8") as f:
            for x in items:
                f.write("%s.mp3\t%s/%s\t%s\n" % (x["key"], x["lang"], x["kind"], x["text"]))
    if not todo:
        return

    key = os.environ.get("AZURE_SPEECH_KEY") or getpass.getpass("Azure speech key (not echoed): ").strip()
    region = os.environ.get("AZURE_SPEECH_REGION", "japaneast").strip()
    url = "https://%s.tts.speech.microsoft.com/cognitiveservices/v1" % region
    t0, done, failed = time.time(), 0, 0
    for i, x in enumerate(todo):
        start = time.time()
        dst = os.path.join(a.outdir, x["key"] + ".mp3")
        try:
            data = synth(url, key, ssml(x, voices))
            with open(dst + ".part", "wb") as f:
                f.write(data)
            os.replace(dst + ".part", dst)
            done += 1
        except Exception as e:
            failed += 1
            print("FAIL", x["key"], x["text"], e, flush=True)
            if "HTTP 401" in str(e):
                sys.exit(1)
        if (i + 1) % 25 == 0 or i + 1 == len(todo):
            print("%d/%d  %ds" % (i + 1, len(todo), time.time() - t0), flush=True)
        rest = a.interval - (time.time() - start)
        if rest > 0 and i + 1 < len(todo):
            time.sleep(rest)
    print("generated", done, "failed", failed, "in", round(time.time() - t0), "s", flush=True)


if __name__ == "__main__":
    main()
