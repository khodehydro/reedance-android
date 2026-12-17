"""Check that every pack on dl.reedance.ir is what the app will accept.

Usage (needs internet, Python 3.8+):  python scripts/check_cdn_packs.py
Songs: packageUrl + packageVersion in pack_distribution_default.json (Studio 1.0.72 deterministic packs, no hash).
The pack must be an RDPACK1/enc-main file; with the `cryptography` package installed it is also decrypted and its
lesson's songId, language and release version are compared with the catalog entry (what the app checks).
Also reports whether each cover link (or a jpg/png/webp/jpeg variant) exists.
"""
import base64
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


def check_song(name, url, language, cover, package_version=None):
    """A song pack (install/DirectSongPack.kt): the version inside must equal the catalog packageVersion (and a versioned name)."""
    import io
    import re
    import zipfile
    try:
        data = fetch(url)
    except (urllib.error.URLError, OSError) as error:
        return f'{name}: DOWNLOAD FAILED {url} ({error})', False
    file = url.rsplit('/', 1)[1]
    versioned = re.fullmatch(r'v([0-9]{6,10})\.rdpack', file)
    problems = []
    if package_version is None:
        problems.append('catalog has no packageVersion (the app never downloads it)')
    if versioned and package_version is not None and int(versioned.group(1)) != package_version:
        problems.append('file name version does not match catalog packageVersion')
    if len(data) < 50 or data[:8] != b'RDPACK1\0':
        return f'{name}: NOT AN RDPACK ({len(data)} bytes)', False
    length = data[8]
    key_id = data[9:9 + length].decode('ascii', 'replace')
    if key_id != 'enc-main':
        return f'{name}: key {key_id!r} (re-export with the new Studio)', False
    detail = f'{len(data)} bytes'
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
    release = lesson.get('release')
    version = release.get('contentVersionCode') if isinstance(release, dict) else None
    if version is None:
        problems.append('the pack has no release (re-export with Studio 1.0.72)')
    elif set(release) != {'contentVersionCode', 'displayVersion'}:
        problems.append('release must hold exactly contentVersionCode and displayVersion (re-export with Studio 1.0.72)')
    if versioned and version is not None and version != int(versioned.group(1)):
        problems.append('release.contentVersionCode does not match the file name')
    if package_version is not None and version is not None and version < package_version:
        problems.append(f'the host still serves version {version}; the catalog expects {package_version}')
    elif package_version is not None and version is not None and version != package_version:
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
        if not source.get('packageUrl'):
            continue
        results.append(check_song(song, source['packageUrl'], source.get('language'), catalog.get(song, {}).get('coverUrl'),
                                      source.get('packageVersion')))
    for line, _ in results:
        print(line)
    failed = sum(not ok for _, ok in results)
    print(f'\n{len(results) - failed}/{len(results)} packs are accepted.')
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
