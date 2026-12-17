"""Bounded RDPACK1 transport/header inspection. NOT decryption or publisher verification.
Usage: python scripts/inspect_rdpack.py /path/to/v000001.rdpack   (or a simple name such as 01.rdpack)
No network, credentials, key discovery or archive extraction is performed.
Deterministic packs (Studio 1.0.72, docs/interop/PACK_FILE_NAMES_FA.md): the name carries the version only, never a hash.
"""
import hashlib
import json
import pathlib
import re
import struct
import sys

MAX_BYTES = 256 * 1024 * 1024
VERSIONED = re.compile(r'v([0-9]{6,10})\.rdpack')
SIMPLE = re.compile(r'[a-z0-9][a-z0-9_-]{0,63}\.rdpack')


def pack_name_version(file_name):
    """The version a versioned name (v000003.rdpack) carries, None for a simple name (01.rdpack); raises otherwise."""
    name = VERSIONED.fullmatch(file_name)
    if name:
        version = int(name[1])
        if not 1 <= version <= 2147483647 or name[1] != f'{version:06d}':
            raise ValueError('Invalid/noncanonical content version in the file name')
        return version
    if re.match(r'v[0-9]', file_name) or not SIMPLE.fullmatch(file_name):
        raise ValueError('Expected vNNNNNN.rdpack or a simple name such as 01.rdpack')
    return None


def inspect_pack(path):
    path = pathlib.Path(path)
    version = pack_name_version(path.name)
    size = path.stat().st_size
    if not 50 <= size <= MAX_BYTES:
        raise ValueError('Package size outside v1 limits')
    digest = hashlib.sha256()
    with path.open('rb') as stream:
        prefix = stream.read(61)  # Maximum v1 header: 29 + 32 bytes.
        digest.update(prefix)
        total = len(prefix)
        while chunk := stream.read(64 * 1024):
            total += len(chunk)
            if total > MAX_BYTES:
                raise ValueError('Stream exceeded package limit')
            digest.update(chunk)
    if total != size:
        raise ValueError('File changed during inspection')
    actual_hash = digest.hexdigest()
    if prefix[:8] != b'RDPACK1\x00':
        raise ValueError('Invalid RDPACK1 magic')
    length = prefix[8]
    if not 1 <= length <= 32:
        raise ValueError('Invalid encryption key ID length')
    header_length = 29 + length
    if len(prefix) < header_length or size < header_length + 16:
        raise ValueError('Truncated header/tag')
    key_id = prefix[9:9 + length].decode('ascii', errors='strict')
    if not re.fullmatch(r'enc-[a-z0-9-]{1,28}', key_id):
        raise ValueError('Invalid encryption key ID')
    plain_length = struct.unpack('>Q', prefix[21 + length:29 + length])[0]
    if not 0 < plain_length <= MAX_BYTES:
        raise ValueError('Plaintext length outside v1 limits')
    if size != header_length + plain_length + 16:
        raise ValueError('Container length differs from header + plaintext + GCM tag')
    return {
        'file_name': path.name,
        'size_bytes': size,
        'sha256': actual_hash,
        'content_version_code': version,  # None: a simple name, the version is inside the pack
        'container': 'RDPACK1',
        'encryption': 'AES-256-GCM',
        'encryption_key_id': key_id,
        'header_bytes': header_length,
        'plaintext_zip_bytes': plain_length,
        'tag_bytes': 16,
        'checks_passed': ['file_name', 'magic', 'key_id_syntax', 'bounded_length'],
        'gcm_authentication': 'not_verified_requires_matching_distribution_key',
        'archive_extraction': 'not_attempted',
        'android_install_or_playback': 'not_tested',
    }


if __name__ == '__main__':
    try:
        if len(sys.argv) != 2:
            raise ValueError(__doc__.strip())
        print(json.dumps(inspect_pack(sys.argv[1]), indent=2, ensure_ascii=False))
    except (ValueError, OSError) as error:
        print(f'Inspection failed: {error}', file=sys.stderr)
        sys.exit(1)
