import hashlib, pathlib, tempfile, unittest
from make_manifest import make_manifest

class ManifestTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(); self.addCleanup(self.tmp.cleanup)
        self.apk = pathlib.Path(self.tmp.name) / 'AstroLife.apk'; self.apk.write_bytes(b'fake fixture')
        self.badging = "package: name='com.astrolife.app' versionCode='1001' versionName='0.3.5'"
    def test_correct(self):
        m=make_manifest(self.badging,self.apk,1001)
        self.assertEqual(m['sha256'],hashlib.sha256(b'fake fixture').hexdigest()); self.assertEqual(m['size'],12); self.assertEqual(m['versionCode'],1001)
    def test_wrong_package(self):
        with self.assertRaises(ValueError): make_manifest(self.badging.replace('com.astrolife.app','com.other.app'),self.apk,1001)
    def test_wrong_version(self):
        with self.assertRaises(ValueError): make_manifest(self.badging,self.apk,1002)
    def test_wrong_name(self):
        with self.assertRaises(ValueError): make_manifest(self.badging.replace('0.3.5','0.3.6'),self.apk,1001)
    def test_empty(self):
        self.apk.write_bytes(b'')
        with self.assertRaises(ValueError): make_manifest(self.badging,self.apk,1001)
    def test_out_of_bounds(self):
        with self.assertRaises(ValueError): make_manifest(self.badging,self.apk,2100000001)
if __name__=='__main__': unittest.main()
