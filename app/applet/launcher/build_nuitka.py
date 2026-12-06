import os
import sys
import subprocess
import shutil
import glob
from pathlib import Path

def main():
    print("=== LowCore Client Nuitka Build Script ===")
    
    # Ensure we are in the launcher directory or repository root
    launcher_dir = Path("launcher")
    if not launcher_dir.exists():
        launcher_dir = Path(".")
        
    os.chdir(launcher_dir)
    print(f"Working directory: {os.getcwd()}")

    # Check python and nuitka
    try:
        import nuitka
        print(f"Found Nuitka version {nuitka.__version__}")
    except ImportError:
        print("Nuitka not installed. Installing required dependencies...")
        subprocess.check_call([sys.executable, "-m", "pip", "install", "nuitka", "PyQt6", "Pillow", "requests", "psutil", "pypresence", "minecraft-launcher-lib", "ordered-set", "zstandard"])

    cmd = [
        sys.executable,
        "-m", "nuitka",
        "--standalone",
        "--mingw64",
        "--assume-yes-for-downloads",
        "--enable-plugin=pyqt6",
        "--include-package=core",
        "--include-package=ui",
        "--windows-console-mode=disable",
        "--output-filename=main.exe",
        "--output-dir=nuitka_dist",
        "--product-name=LowCore Client",
        "--file-description=LowCore Client",
        "--company-name=LowCore Studios",
        "--file-version=1.3.4.0",
        "--product-version=1.3.4.0"
    ]

    if os.path.exists("assets/logo.ico"):
        cmd.append("--windows-icon-from-ico=assets/logo.ico")
    if os.path.exists("assets"):
        cmd.append("--include-data-dir=assets=assets")
    if os.path.exists("bundled"):
        cmd.append("--include-data-dir=bundled=bundled")

    cmd.append("main.py")

    print(f"Running Nuitka command: {' '.join(cmd)}")
    subprocess.check_call(cmd)

    # Copy VC++ runtimes if on Windows
    if sys.platform == "win32":
        dist_dirs = list(Path("nuitka_dist").glob("*.dist"))
        if dist_dirs:
            dist_path = dist_dirs[0]
            py_root = Path(sys.executable).parent
            vc_dlls = ["vcruntime140.dll", "vcruntime140_1.dll", "msvcp140.dll", "msvcp140_1.dll", "msvcp140_2.dll", "concrt140.dll"]
            for dll in vc_dlls:
                dst = dist_path / dll
                if not dst.exists():
                    cand_py = py_root / dll
                    cand_sys = Path(os.environ.get("WINDIR", "C:\\Windows")) / "System32" / dll
                    if cand_py.exists():
                        shutil.copy2(cand_py, dst)
                        print(f"Bundled {dll} from Python dir")
                    elif cand_sys.exists():
                        shutil.copy2(cand_sys, dst)
                        print(f"Bundled {dll} from System32")

    print("Nuitka build completed successfully in launcher/nuitka_dist!")

if __name__ == "__main__":
    main()
