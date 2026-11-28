import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
SRC=ROOT/'app/src/main/java/com/astrolife/app/MainActivity.kt'
class AutoUpdateWiring(unittest.TestCase):
    def test_schedule_after_ready(self):
        s=SRC.read_text(); b=s.split('fun markReady()',1)[1].split('fun voices()',1)[0]
        self.assertLess(b.index('startupReady = true'),b.index('scheduleUpdateCheck()'))
    def test_pause_and_destroy(self):
        s=SRC.read_text(); p=s.split('override fun onPause()',1)[1].split('private var tts',1)[0]; d=s.split('override fun onDestroy()',1)[1].split('private fun checkForUpdates',1)[0]
        self.assertIn('updateForeground = false',p); self.assertIn('removeCallbacks(updateTick)',p); self.assertIn('removeCallbacks(updateTick)',d); self.assertIn('updateExecutor.shutdownNow()',d)
    def test_update_check_separate_and_opt_out(self):
        s=SRC.read_text(); b=s.split('private fun checkForUpdates',1)[1].split('private fun openRelease',1)[0]
        self.assertIn('updateExecutor.execute',b); self.assertNotIn('networkExecutor.execute',b); self.assertIn('if (!manual ||',b); self.assertIn('auto_update_check',s)
    def test_no_self_install_permission(self):
        m=(ROOT/'app/src/main/AndroidManifest.xml').read_text();self.assertNotIn('REQUEST_INSTALL_PACKAGES',m);self.assertNotIn('RECEIVE_BOOT_COMPLETED',m)
