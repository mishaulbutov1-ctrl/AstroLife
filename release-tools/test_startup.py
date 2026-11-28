import os, pathlib, subprocess, tempfile, unittest

TOOLS = pathlib.Path(__file__).resolve().parent
APP = TOOLS.parent / 'app/src/main/java/com/astrolife/app/MainActivity.kt'
FAKE_ADB = '''#!/bin/bash
case "$*" in
  'shell am start -W -n com.astrolife.app/.MainActivity') echo 'Status: ok';;
  'logcat -d -s AstroLifeStartup:I *:S')
    case "$SCENARIO" in
      startup) echo 'E AstroLifeStartup: Startup failed: java.lang.NullPointerException';;
      notready) echo 'no marker';;
      both) printf 'UI_READY\\nStartup failed\\n';;
      *) echo 'I AstroLifeStartup: UI_READY';;
    esac;;
  'logcat -d') if [[ "$SCENARIO" == fatal ]]; then printf 'FATAL EXCEPTION: main\\nProcess: com.astrolife.app, PID: 123\\n'; fi;;
  'shell dumpsys activity activities') if [[ "$SCENARIO" != background ]]; then echo 'topResumedActivity: com.astrolife.app/.MainActivity'; fi;;
  'shell pidof com.astrolife.app') if [[ "$SCENARIO" == dead ]]; then exit 1; else echo 123; fi;;
  'exec-out screencap -p') echo screenshot;;
  *) :;;
esac
'''
class StartupRegression(unittest.TestCase):
    def test_decor_order(self):
        s=APP.read_text().split('private fun setupScreen() {',1)[1].split('override fun onDestroy()',1)[0]
        self.assertNotIn('window.insetsController',s)
        self.assertLess(s.index('setContentView(root)'),s.index('window.setDecorFitsSystemWindows(false)'))
        self.assertLess(s.index('setContentView(root)'),s.index('view.windowInsetsController'))
    def run_scenario(self, scenario, expected):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)
            for name, content in [('adb',FAKE_ADB),('sleep','#!/bin/sh\nexit 0\n')]:
                f=p/name;f.write_text(content);f.chmod(0o755)
            r=subprocess.run(['bash',str(TOOLS/'smoke_android.sh')],cwd=p,env={**os.environ,'PATH':str(p)+os.pathsep+os.environ['PATH'],'SCENARIO':scenario},capture_output=True,text=True,timeout=10)
            self.assertEqual(r.returncode,0 if not expected else 1,r.stdout+r.stderr)
            self.assertTrue((p/'qa-android/screenshot-1.png').exists())
            if expected: self.assertIn(expected,r.stderr)
            else: self.assertIn('run 2 passed',r.stdout); self.assertTrue((p/'qa-android/screenshot-2.png').exists())
    def test_success(self): self.run_scenario('ok','')
    def test_startup_error(self): self.run_scenario('startup','native startup exception')
    def test_ready_and_error(self): self.run_scenario('both','native startup exception')
    def test_no_ui(self): self.run_scenario('notready','UI_READY missing')
    def test_process_gone(self): self.run_scenario('dead','app process missing')
    def test_background(self): self.run_scenario('background','app is not in foreground')
    def test_fatal(self): self.run_scenario('fatal','fatal exception')
if __name__=='__main__': unittest.main()
