import ctypes
import os
import sys
from typing import List


class OptimizationEngine:
    """True Multicore CPU & JVM tuning for Minecraft launched through LowCore Client."""

    @staticmethod
    def _memory_info():
        try:
            import psutil
            vm = psutil.virtual_memory()
            return vm.total // (1024 * 1024), vm.available // (1024 * 1024)
        except Exception:
            pass
        if sys.platform == "win32":
            try:
                class _MEMSTAT(ctypes.Structure):
                    _fields_ = [
                        ("dwLength", ctypes.c_uint32),
                        ("dwMemoryLoad", ctypes.c_uint32),
                        ("ullTotalPhys", ctypes.c_uint64),
                        ("ullAvailPhys", ctypes.c_uint64),
                        ("ullTotalPageFile", ctypes.c_uint64),
                        ("ullAvailPageFile", ctypes.c_uint64),
                        ("ullTotalVirtual", ctypes.c_uint64),
                        ("ullAvailVirtual", ctypes.c_uint64),
                        ("ullAvailExtendedVirtual", ctypes.c_uint64),
                    ]

                st = _MEMSTAT()
                st.dwLength = ctypes.sizeof(_MEMSTAT)
                if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(st)):
                    return int(st.ullTotalPhys // (1024 * 1024)), int(st.ullAvailPhys // (1024 * 1024))
            except Exception:
                pass
        elif hasattr(os, "sysconf"):
            try:
                pages = os.sysconf("SC_PHYS_PAGES")
                page_size = os.sysconf("SC_PAGE_SIZE")
                if pages > 0 and page_size > 0:
                    total_mb = int((pages * page_size) // (1024 * 1024))
                    return total_mb, total_mb // 2
            except Exception:
                pass
        return None, None

    @staticmethod
    def detect_cpu_count() -> int:
        return max(1, os.cpu_count() or 4)

    @staticmethod
    def detect_physical_cores() -> int:
        try:
            import psutil
            phys = psutil.cpu_count(logical=False)
            if phys:
                return max(1, int(phys))
        except Exception:
            pass
        logical = OptimizationEngine.detect_cpu_count()
        return max(1, logical // 2) if logical >= 4 else logical

    @staticmethod
    def resolve_core_count(multicore_enabled: bool = True, cpu_cores: int = 0) -> int:
        """Resolve active CPU cores passed to -XX:ActiveProcessorCount and OS affinity."""
        total_cores = OptimizationEngine.detect_cpu_count()
        if not multicore_enabled:
            return 1
        try:
            requested = int(cpu_cores or 0)
        except (TypeError, ValueError):
            requested = 0
        if requested > 0:
            return max(1, min(total_cores, requested))
        # Auto: use all cores on 2–4 core CPUs, or leave 1 core free for OS/GPU on larger CPUs
        return max(2, total_cores - 1) if total_cores > 4 else total_cores

    @staticmethod
    def resolve_thread_count(
        multicore_enabled: bool = True,
        cpu_threads: int = 0,
        cpu_cores: int = 0,
    ) -> int:
        """Pick parallel GC / JIT / worker threads paired with the active core count."""
        total_cores = OptimizationEngine.detect_cpu_count()
        active_cores = OptimizationEngine.resolve_core_count(multicore_enabled, cpu_cores)
        if not multicore_enabled:
            return 1
        try:
            requested = int(cpu_threads or 0)
        except (TypeError, ValueError):
            requested = 0
        if requested > 0:
            return max(2, min(total_cores, requested))
        return max(2, active_cores) if total_cores > 1 else 1

    @staticmethod
    def recommend_hardware_profile() -> dict:
        """Analyze system RAM and CPU topology to recommend optimal LowCore allocation & multicore settings."""
        total_mb, _ = OptimizationEngine._memory_info()
        if not total_mb or total_mb < 1024:
            total_mb = 8192
        logical_cores = OptimizationEngine.detect_cpu_count()
        physical_cores = OptimizationEngine.detect_physical_cores()

        if total_mb >= 28000:
            rec_ram = 12288
        elif total_mb >= 16000:
            rec_ram = 8192
        elif total_mb >= 12000:
            rec_ram = 6144
        elif total_mb >= 7800:
            rec_ram = 4096
        elif total_mb >= 5800:
            rec_ram = 3072
        else:
            rec_ram = 2048

        multicore_on = logical_cores >= 4
        rec_cores = OptimizationEngine.resolve_core_count(multicore_on, 0)
        rec_threads = OptimizationEngine.resolve_thread_count(multicore_on, 0, 0)
        return {
            "total_ram_mb": int(total_mb),
            "physical_cores": int(physical_cores),
            "logical_cores": int(logical_cores),
            "recommended_ram_mb": int(rec_ram),
            "recommended_cores": int(rec_cores),
            "recommended_threads": int(rec_threads),
            "multicore_enabled": bool(multicore_on),
        }

    @staticmethod
    def detect_legacy_gpu() -> str:
        """
        Detect legacy Intel HD 2000/2500/3000/4000 (Sandy/Ivy Bridge, OpenGL <= 4.0)
        or Microsoft Basic Display Adapter GPUs that crash with aggressive OpenGL 4.4+
        mods like ImmediatelyFast / RRLS on older laptops (e.g. ThinkPad T430).
        Returns the matched GPU description string, or "" if modern / unknown.
        """
        if sys.platform == "win32":
            try:
                import winreg
                base_key = r"SYSTEM\CurrentControlSet\Control\Class\{4d36e968-e325-11ce-bfc1-08002be10318}"
                descs = []
                with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, base_key) as root:
                    for i in range(16):
                        try:
                            subname = winreg.EnumKey(root, i)
                        except OSError:
                            break
                        if not subname.isdigit():
                            continue
                        try:
                            with winreg.OpenKey(root, subname) as sk:
                                desc, _ = winreg.QueryValueEx(sk, "DriverDesc")
                                if desc:
                                    descs.append(str(desc).strip())
                        except OSError:
                            continue
                # If a discrete/modern GPU is also present (e.g. NVIDIA/AMD/Intel Arc/UHD/Iris), don't flag legacy
                modern_markers = ("nvidia", "geforce", "rtx", "gtx", "quadro", "radeon", "amd ", "rx ", "intel(r) arc", "iris", "uhd")
                for d in descs:
                    dl = d.lower()
                    if any(m in dl for m in modern_markers):
                        return ""
                legacy_markers = (
                    "hd graphics 4000",
                    "hd graphics 3000",
                    "hd graphics 2500",
                    "hd graphics 2000",
                    "hd graphics 4400",
                    "hd graphics 4600",
                    "graphics media accelerator",
                    "gma ",
                    "microsoft basic display",
                )
                for d in descs:
                    dl = d.lower()
                    if any(m in dl for m in legacy_markers):
                        return d
                    if dl in ("intel(r) hd graphics", "intel hd graphics"):
                        return d
            except Exception:
                pass
        return ""

    @staticmethod
    def build_high_tier_jvm_args(
        ram_mb: int,
        multicore_enabled: bool = True,
        cpu_threads: int = 0,
        cpu_cores: int = 0,
    ) -> List[str]:
        total_cores = OptimizationEngine.detect_cpu_count()
        active_cores = OptimizationEngine.resolve_core_count(multicore_enabled, cpu_cores)
        threads = OptimizationEngine.resolve_thread_count(multicore_enabled, cpu_threads, cpu_cores)
        conc_threads = max(1, threads // 2)
        # HotSpot TieredCompilation requires CICompilerCount >= 2 (1 causes immediate JVM startup failure)
        jit_threads = max(2, min(8, active_cores)) if multicore_enabled else 2
        forkjoin_parallelism = max(1, active_cores - 1) if multicore_enabled else 1

        ram_mb = max(1024, int(ram_mb or 2048))
        total_mb, avail_mb = OptimizationEngine._memory_info()
        if total_mb:
            # Never hand the game more than 75% of the machine's RAM.
            ram_mb = max(1024, min(ram_mb, int(total_mb * 0.75)))

        # Use a modest initial heap (-Xms) so 4–8 GB laptops don't fail VirtualAlloc on startup
        init_ram_mb = min(ram_mb, 1024 if ram_mb >= 4096 else 512)
        if avail_mb and avail_mb < init_ram_mb + 256:
            init_ram_mb = max(256, min(init_ram_mb, max(256, int(avail_mb * 0.5))))

        # Scale G1 heap region size to heap size (32M on 1–2 GB heaps wastes memory and causes OOM)
        if ram_mb <= 2048:
            g1_region = "4M"
        elif ram_mb <= 4096:
            g1_region = "8M"
        elif ram_mb <= 8192:
            g1_region = "16M"
        else:
            g1_region = "32M"

        args = [
            f"-Xms{init_ram_mb}M",
            f"-Xmx{ram_mb}M",
            "-XX:+UnlockExperimentalVMOptions",
            f"-XX:ActiveProcessorCount={active_cores}",
            "-XX:+UseG1GC",
            f"-XX:ParallelGCThreads={threads}",
            f"-XX:ConcGCThreads={conc_threads}",
            f"-XX:CICompilerCount={jit_threads}",
            "-XX:G1ReservePercent=15",
            f"-XX:G1HeapRegionSize={g1_region}",
            "-XX:InitiatingHeapOccupancyPercent=45",
            "-XX:G1MixedGCLiveThresholdPercent=85",
        ]

        if multicore_enabled and active_cores >= 2:
            args += [
                "-XX:+ParallelRefProcEnabled",
                f"-Djava.util.concurrent.ForkJoinPool.common.parallelism={forkjoin_parallelism}",
            ]

        args += [
            f"-Dlowcore.multicore={'true' if multicore_enabled else 'false'}",
            f"-Dlowcore.multicore.cores={active_cores}",
            f"-Dlowcore.worker.threads={threads}",
            f"-Dlowcore.cpu.cores={total_cores}",
            "-XX:+DisableExplicitGC",
            "-XX:+UseStringDeduplication",
            "-XX:MaxGCPauseMillis=20",
            "-Dsun.rmi.dgc.server.gcInterval=2147483646",
            "-Dsun.rmi.dgc.client.gcInterval=2147483646",
            "-Djdk.tls.client.protocols=TLSv1.2,TLSv1.3",
            "-Dlog4j2.formatMsgNoLookups=true",
        ]
        return args

    @staticmethod
    def apply_process_core_affinity(
        pid: int,
        multicore_enabled: bool = True,
        cpu_cores: int = 0,
    ) -> int:
        """Apply OS-level CPU core affinity (and priority on Windows) to the launched JVM PID."""
        if not pid:
            return 0
        total_cores = OptimizationEngine.detect_cpu_count()
        try:
            requested = int(cpu_cores or 0)
        except (TypeError, ValueError):
            requested = 0

        if not multicore_enabled:
            target_count = 1
        elif requested > 0:
            target_count = max(1, min(total_cores, requested))
        else:
            # In Auto multicore mode, unlock all CPU cores at the OS scheduler level
            # while -XX:ActiveProcessorCount guides Java's thread pools cleanly.
            target_count = total_cores

        core_list = list(range(target_count))

        if sys.platform == "win32":
            try:
                from ctypes import wintypes
                PROCESS_SET_INFORMATION = 0x0200
                PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
                ABOVE_NORMAL_PRIORITY_CLASS = 0x00008000
                NORMAL_PRIORITY_CLASS = 0x00000020
                k32 = ctypes.WinDLL("kernel32", use_last_error=False)
                k32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
                k32.OpenProcess.restype = wintypes.HANDLE
                k32.SetProcessAffinityMask.argtypes = [wintypes.HANDLE, ctypes.c_size_t]
                k32.SetProcessAffinityMask.restype = wintypes.BOOL
                k32.SetPriorityClass.argtypes = [wintypes.HANDLE, wintypes.DWORD]
                k32.SetPriorityClass.restype = wintypes.BOOL
                k32.CloseHandle.argtypes = [wintypes.HANDLE]
                k32.CloseHandle.restype = wintypes.BOOL

                handle = k32.OpenProcess(
                    PROCESS_SET_INFORMATION | PROCESS_QUERY_LIMITED_INFORMATION,
                    False,
                    int(pid),
                )
                if handle:
                    try:
                        mask = 0
                        for idx in core_list:
                            if idx < 64:
                                mask |= (1 << idx)
                        if mask:
                            k32.SetProcessAffinityMask(handle, ctypes.c_size_t(mask))
                        prio = ABOVE_NORMAL_PRIORITY_CLASS if multicore_enabled else NORMAL_PRIORITY_CLASS
                        k32.SetPriorityClass(handle, prio)
                    finally:
                        k32.CloseHandle(handle)
                return len(core_list)
            except Exception:
                pass

        if hasattr(os, "sched_setaffinity"):
            try:
                os.sched_setaffinity(int(pid), set(core_list))
                return len(core_list)
            except Exception:
                pass

        try:
            import psutil
            psutil.Process(int(pid)).cpu_affinity(core_list)
            return len(core_list)
        except Exception:
            return len(core_list)
