import ctypes
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from hidden import hidden


@unittest.skipUnless(os.name == "nt", "Win32")
class HiddenTest(unittest.TestCase):
    def test_timeout_keeps_unrelated_process_alive(self):
        cmd = [sys.executable, "-c", "import os,time; print(os.getpid(), flush=True); time.sleep(20)"]
        with tempfile.TemporaryDirectory() as tmp, subprocess.Popen(cmd, stdout=subprocess.DEVNULL, creationflags=subprocess.CREATE_NO_WINDOW) as unrelated:
            try:
                with self.assertRaises(TimeoutError):
                    hidden(cmd, Path(tmp), Path(tmp) / "out", 1)
                pid = int((Path(tmp) / "out").read_bytes())
                kernel = ctypes.WinDLL("kernel32", use_last_error=True)
                kernel.OpenProcess.restype = ctypes.c_void_p
                handle = kernel.OpenProcess(0x00100000, False, pid)  # SYNCHRONIZE
                if handle:
                    try:
                        self.assertEqual(kernel.WaitForSingleObject(ctypes.c_void_p(handle), 0), 0)
                    finally:
                        kernel.CloseHandle(ctypes.c_void_p(handle))
                else:
                    self.assertEqual(ctypes.get_last_error(), 87)  # PID no longer exists
                self.assertIsNone(unrelated.poll())
            finally:
                unrelated.terminate()
