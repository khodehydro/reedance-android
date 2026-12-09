"""Check that every pack on dl.reedance.ir is what the app will accept.

Usage (needs internet, Python 3.8+):  python scripts/check_cdn_packs.py
Songs (Studio 1.0.28+, no manifests): packageUrl in pack_distribution_default.json. The pack must be an
RDPACK1/enc-main file; with the `cryptography` package installed it is also decrypted and its lesson's
songId, language and release version are compared with the catalog entry (what the app checks).
ReeTalk: downloadUrl/downloadBytes/downloadSha256 in reetalk_catalog.json.
Also reports whether each cover link (or a jpg/png/webp/jpeg variant) exists.
"""
import base64
import hashlib
import json
import pathlib
import sys
import urllib.error
import urllib.request

ASSETS = pathlib.Path(__file__).resolve().parents[1] / 'android/app/src/main/assets'
ENC_MAIN = bytes.fromhex('54a096a2fab980c58aae27f6b92e2716ea5c55ad8de1644c37fc4717ed0f2000')  # Studio pack key (public)


def b64(value):
    return base64.urlsafe_b64decode(value + '=' * (-len(value) % 4))


def fetch(url):
    request = urllib.request.Request(url, headers={'User-Agent': 'reedance-cdn-check'})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def exists(url):
    try:
        request = urllib.request.Request(url, method='HEAD', headers={'User-Agent': 'reedance-cdn-check'})
        with urllib.request.urlopen(request, timeout=30) as response:
            return 200 <= response.status < 300
    except (urllib.error.URLError, OSError):
        return False


def cover_status(url):
    stem, _, extension = url.rpartition('.')
    for candidate in [url] + [f'{stem}.{other}' for other in ['jpg', 'png', 'webp', 'jpeg'] if other != extension.lower()]:
        if exists(candidate):
            return 'cover OK' if candidate == url else f'cover OK ({candidate.rsplit("/", 1)[1]})'
    return 'cover MISSING'


def check(name, url, size, sha256, cover):
    try:
        data = fetch(url)
    except (urllib.error.URLError, OSError) as error:
        return f'{name}: DOWNLOAD FAILED {url} ({error})', False
    ok = len(data) == size and hashlib.sha256(data).hexdigest() == sha256 and data[:8] == b'RDPACK1\0'
    status = 'OK' if ok else f'MISMATCH (got {len(data)} bytes, sha {hashlib.sha256(data).hexdigest()[:12]}…)'
    return f'{name}: pack {status}; {cover_status(cover) if cover else "no cover link"}', ok


def check_song(name, url, language, cover, package_version=None, package_sha256=None):
    """A pack-only song (install/DirectSongPack.kt); optional catalog packageVersion/packageSha256 must match."""
    import io
    import re
    import zipfile
    try:
        data = fetch(url)
    except (urllib.error.URLError, OSError) as error:
        return f'{name}: DOWNLOAD FAILED {url} ({error})', False
    sha = hashlib.sha256(data).hexdigest()
    file = url.rsplit('/', 1)[1]
    versioned = re.fullmatch(r'v([0-9]{6,10})-([a-f0-9]{64})\.rdpack', file)
    problems = []
    if versioned and versioned.group(2) != sha:
        problems.append('sha256 does not match the file name')
    if package_sha256 and package_sha256 != sha:
        problems.append('sha256 does not match catalog packageSha256 (hosted file differs from the reviewed one)')
    if len(data) < 50 or data[:8] != b'RDPACK1\0':
        return f'{name}: NOT AN RDPACK ({len(data)} bytes)', False
    length = data[8]
    key_id = data[9:9 + length].decode('ascii', 'replace')
    if key_id != 'enc-main':
        return f'{name}: key {key_id!r} (re-export with the new Studio)', False
    detail = f'{len(data)} bytes, sha {sha[:12]}…'
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    except ImportError:
        return f'{name}: pack header OK ({detail}; pip install cryptography to check the lesson); {cover_status(cover) if cover else "no cover link"}', not problems
    header = data[:29 + length]
    try:
        plain = AESGCM(ENC_MAIN).decrypt(data[9 + length:21 + length], data[29 + length:], header)
        lesson = json.loads(zipfile.ZipFile(io.BytesIO(plain)).read('lesson.json'))
    except Exception as error:  # noqa: BLE001 - any failure means the app refuses the pack
        return f'{name}: DECRYPT/READ FAILED ({type(error).__name__})', False
    version = (lesson.get('release') or {}).get('contentVersionCode') or (int(versioned.group(1)) if versioned else 1)
    if versioned and lesson.get('release') and lesson['release'].get('contentVersionCode') != int(versioned.group(1)):
        problems.append('release.contentVersionCode does not match the file name')
    if package_version is not None and not (lesson.get('release') or {}).get('contentVersionCode') and not versioned:
        problems.append('catalog announces packageVersion but the pack has no release (re-export with Studio 1.0.31+)')
    if package_version is not None and version != package_version:
        problems.append(f'version {version} does not match catalog packageVersion {package_version}')
    if lesson.get('songId') != name:
        problems.append(f'songId is {lesson.get("songId")!r}, catalog expects {name!r}')
    if lesson.get('targetLanguage') != language:
        problems.append(f'language is {lesson.get("targetLanguage")!r}, catalog expects {language!r}')
    status = 'OK' if not problems else 'PROBLEM: ' + '; '.join(problems)
    return f'{name}: pack {status} (version {version}, {detail}); {cover_status(cover) if cover else "no cover link"}', not problems


def main():
    results = []
    distribution = json.loads((ASSETS / 'pack_distribution_default.json').read_text(encoding='utf-8'))
    catalog = {song['id']: song for song in json.loads((ASSETS / 'catalog_preview.json').read_text(encoding='utf-8'))}
    for song, source in distribution['songs'].items():
        if source.get('manifestUrl') or source.get('manifestAsset') or not source.get('packageUrl'):
            continue
        results.append(check_song(song, source['packageUrl'], source.get('language'), catalog.get(song, {}).get('coverUrl'),
                                      source.get('packageVersion'), source.get('packageSha256')))
    reetalk = json.loads((ASSETS / 'reetalk_catalog.json').read_text(encoding='utf-8'))
    for dialogue, entry in reetalk['scenarioMetadata'].items():
        if entry.get('downloadUrl'):
            results.append(check(dialogue, entry['downloadUrl'], entry['downloadBytes'], entry['downloadSha256'], entry.get('coverUrl')))
    for key, entry in reetalk.get('topicMetadata', {}).items():
        print(f'season {key}: {cover_status(entry["coverUrl"])}')
    for line, _ in results:
        print(line)
    failed = sum(not ok for _, ok in results)
    print(f'\n{len(results) - failed}/{len(results)} packs are accepted (songs) / match their catalog pin (ReeTalk).')
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
