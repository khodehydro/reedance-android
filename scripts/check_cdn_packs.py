"""Check that every pack on dl.reedance.ir is exactly the file its signed manifest / catalog pin expects.

Usage (needs internet, Python 3.8+, no extra packages):  python scripts/check_cdn_packs.py
Songs: assets/packs/<song>/latest.json + packageUrl in pack_distribution_default.json.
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


def main():
    results = []
    distribution = json.loads((ASSETS / 'pack_distribution_default.json').read_text(encoding='utf-8'))
    catalog = {song['id']: song for song in json.loads((ASSETS / 'catalog_preview.json').read_text(encoding='utf-8'))}
    for song, source in distribution['songs'].items():
        if not source.get('manifestAsset') or not source.get('packageUrl'):
            continue
        package = json.loads(b64(json.loads((ASSETS / source['manifestAsset']).read_text())['payload']))['package']
        results.append(check(song, source['packageUrl'], package['sizeBytes'], package['sha256'], catalog.get(song, {}).get('coverUrl')))
    reetalk = json.loads((ASSETS / 'reetalk_catalog.json').read_text(encoding='utf-8'))
    for dialogue, entry in reetalk['scenarioMetadata'].items():
        if entry.get('downloadUrl'):
            results.append(check(dialogue, entry['downloadUrl'], entry['downloadBytes'], entry['downloadSha256'], entry.get('coverUrl')))
    for key, entry in reetalk.get('topicMetadata', {}).items():
        print(f'season {key}: {cover_status(entry["coverUrl"])}')
    for line, _ in results:
        print(line)
    failed = sum(not ok for _, ok in results)
    print(f'\n{len(results) - failed}/{len(results)} packs match their signed manifest / catalog pin.')
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
