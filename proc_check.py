from pathlib import Path
import subprocess

out = Path(r"E:\qqbot\proc_check.txt")
try:
    cp = subprocess.run(
        ["tasklist", "/FI", "IMAGENAME eq pythonw.exe", "/FO", "CSV"],
        capture_output=True,
        text=True,
        timeout=10,
    )
    out.write_text(cp.stdout + "\n---STDERR---\n" + cp.stderr, encoding="utf-8")
except Exception as exc:
    out.write_text(repr(exc), encoding="utf-8")
