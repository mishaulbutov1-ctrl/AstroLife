"""Fail closed if the APK build metadata does not match the release contract."""
import hashlib, json, pathlib, re, sys

def make_manifest(badging, apk, expected):
    if not 1 <= expected <= 2100000000:
        raise ValueError('versionCode out of bounds')
    m = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging, re.M)
    if not m or m.groups() != ('com.astrolife.app', str(expected), '0.3.5'):
        raise ValueError('APK metadata does not match expected package and version')
    size = apk.stat().st_size
    if not 1 <= size <= 80 * 1024 * 1024:
        raise ValueError('APK size out of bounds')
    with apk.open('rb') as f:
        digest = hashlib.file_digest(f, 'sha256').hexdigest()
    return {'schema': 1, 'package': 'com.astrolife.app', 'versionName': '0.3.5', 'versionCode': expected,
            'size': size, 'sha256': digest, 'notes': 'Исправления AstroLife. Подробности — в GitHub Releases.'}

if __name__ == '__main__':
    badging, out, expected = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), int(sys.argv[3])
    manifest = make_manifest(badging.read_text(), out / 'AstroLife.apk', expected)
    (out / 'update.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
