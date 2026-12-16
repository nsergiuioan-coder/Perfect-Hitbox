import ctypes
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch

from hidden import hidden


@unittest.skipUnless(os.name == "nt", "Win32")
class HiddenTest(unittest.TestCase):
    def test_broken_output_still_terminates_isolated_child(self):
        user, kernel = Mock(), Mock()
        user.CreateDesktopW.return_value = 42
        kernel.WaitForSingleObject.side_effect = [258, 0]
        with tempfile.TemporaryDirectory() as tmp, patch("ctypes.WinDLL", side_effect=[user, kernel]), \
                patch("builtins.print", side_effect=BrokenPipeError):
            with self.assertRaises(BrokenPipeError):
                hidden(["child"], Path(tmp), Path(tmp) / "out")
        kernel.TerminateProcess.assert_called_once()
        self.assertEqual(kernel.CloseHandle.call_count, 2)
        user.CloseDesktop.assert_called_once()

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
