"""Run one Windows lab child on a private desktop, with no fallback to the active one."""

import ctypes as c
import ctypes.wintypes as t
import os
from pathlib import Path
import subprocess
import uuid


class Startup(c.Structure):
    _fields_ = ([("cb", t.DWORD), ("reserved", t.LPWSTR), ("desktop", t.LPWSTR), ("title", t.LPWSTR)]
                + [(key, t.DWORD) for key in "x y sx sy xch ych attr flags".split()]
                + [("show", t.WORD), ("cb2", t.WORD), ("reserved2", c.c_void_p),
                   ("inp", t.HANDLE), ("out", t.HANDLE), ("err", t.HANDLE)])


class Process(c.Structure):
    _fields_ = [("proc", t.HANDLE), ("thread", t.HANDLE), ("pid", t.DWORD), ("tid", t.DWORD)]


def hidden(args, directory: Path, log: Path, seconds=240):
    if os.name != "nt":
        raise RuntimeError("Private desktop unavailable on this platform")
    import msvcrt

    user = c.WinDLL("user32", use_last_error=True)
    kernel = c.WinDLL("kernel32", use_last_error=True)
    user.CreateDesktopW.restype = t.HANDLE
    name = "PH_" + uuid.uuid4().hex
    desktop = user.CreateDesktopW(name, None, None, 0, 0x1ff, None)
    if not desktop:
        raise c.WinError(c.get_last_error())
    try:
        # STARTF_USESTDHANDLES + STARTF_USESHOWWINDOW / SW_HIDE, CREATE_NO_WINDOW.
        with log.open("wb") as out, open(os.devnull, "rb") as inp:
            for file in (out, inp):
                os.set_inheritable(file.fileno(), True)
            si = Startup(cb=c.sizeof(Startup), desktop=name, flags=257,
                         inp=msvcrt.get_osfhandle(inp.fileno()), out=msvcrt.get_osfhandle(out.fileno()),
                         err=msvcrt.get_osfhandle(out.fileno()))
            pi = Process()
            env = dict(os.environ, ALSOFT_DRIVERS="null")
            block = c.create_unicode_buffer("\0".join(f"{k}={env[k]}" for k in sorted(env)) + "\0")
            cmd = c.create_unicode_buffer(subprocess.list2cmdline(args))
            if not kernel.CreateProcessW(None, cmd, None, None, True, 0x08000400, block,
                                         str(directory), c.byref(si), c.byref(pi)):
                raise c.WinError(c.get_last_error())
            proc = t.HANDLE(pi.proc)
            try:
                print(f"Isolated PID {pi.pid} -> {log}", flush=True)
                status = kernel.WaitForSingleObject(proc, int(seconds * 1000))
                if status == 258:
                    raise TimeoutError(f"Lab process {pi.pid}, log {log}")
                code = t.DWORD()
                if status or not kernel.GetExitCodeProcess(proc, c.byref(code)):
                    raise c.WinError(c.get_last_error())
                if code.value:
                    raise RuntimeError(f"Lab exit code {code.value}, log {log}")
            finally:
                if kernel.WaitForSingleObject(proc, 0) == 258:
                    kernel.TerminateProcess(proc, 1)
                    kernel.WaitForSingleObject(proc, 5000)
                kernel.CloseHandle(proc)
                kernel.CloseHandle(t.HANDLE(pi.thread))
    finally:
        user.CloseDesktop(t.HANDLE(desktop))
