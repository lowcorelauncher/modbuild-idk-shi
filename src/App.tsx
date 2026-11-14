import { useEffect, useMemo, useState } from 'react';
import {
  Check,
  Copy,
  Download,
  FileCode2,
  FolderArchive,
  Search,
} from 'lucide-react';

interface FixedFileMeta {
  id: string;
  path: string;
  filename: string;
  downloadUrl: string;
  bytes: number;
  summary: string;
}

interface IssueFix {
  id: number;
  title: string;
  files: string;
  details: string;
}

const FIXED_FILES: FixedFileMeta[] = [
  {
    id: 'main_window',
    path: 'ui/main_window.py',
    filename: 'main_window.py',
    downloadUrl: '/downloads/ui/main_window.py',
    bytes: 354121,
    summary:
      'LowCore Client branding, deep low-RAM optimization (fixed 64-bit Windows working-set/heap trimming ctypes signatures, lazy Settings subpage construction, lazy AuthService imports, 48h Mojang version disk cache, compact 2-widget header brand labels, capped 256 KB QPixmapCache/LRU caches, dialog deleteLater cleanup), Play↔Content Browser instance sync, Settings cards, and 3D block showcase.',
  },
  {
    id: 'avatar_service',
    path: 'core/avatar_service.py',
    filename: 'avatar_service.py',
    downloadUrl: '/downloads/core/avatar_service.py',
    bytes: 5903,
    summary:
      'Lazy-imports requests inside _download_head() so cached account avatars do not load OpenSSL/urllib3/certifi at startup.',
  },
  {
    id: 'instance_manager',
    path: 'core/instance_manager.py',
    filename: 'instance_manager.py',
    downloadUrl: '/downloads/core/instance_manager.py',
    bytes: 17403,
    summary:
      'Atomic update_instance() and set_instance_icon(), plus lazy-imported requests/xml/JavaManager inside loader prep so startup instance listing stays zero-overhead.',
  },
  {
    id: 'theme_manager',
    path: 'core/theme_manager.py',
    filename: 'theme_manager.py',
    downloadUrl: '/downloads/core/theme_manager.py',
    bytes: 19930,
    summary:
      'Translucent QDialog shell support, tightened QLineEdit padding, clean focusable QSpinBox rules with hidden native stepper boxes, and opaque SettingsTable / QHeaderView QSS rules across every theme.',
  },
  {
    id: 'discord_rpc',
    path: 'core/discord_rpc.py',
    filename: 'discord_rpc.py',
    downloadUrl: '/downloads/core/discord_rpc.py',
    bytes: 2068,
    summary:
      'Updated Discord Rich Presence status tooltips to display LowCore Client.',
  },
  {
    id: 'i18n',
    path: 'core/i18n.py',
    filename: 'i18n.py',
    downloadUrl: '/downloads/core/i18n.py',
    bytes: 3871,
    summary:
      'Updated English, Arabic, and German localization strings from Launcher to Client.',
  },
];

const RESOLVED_ISSUES: IssueFix[] = [
  {
    id: 1,
    title: 'Slow initial startup (~5s delay)',
    files: 'ui/main_window.py',
    details:
      'Removed the 3s blocking splash sequence, replaced pixel-by-pixel logo trimming with cached RGBA byte slicing, moved Microsoft avatar fetching to non-blocking background threads, and deferred version/Discord RPC init.',
  },
  {
    id: 2,
    title: 'Window controls too close to Kill Minecraft',
    files: 'ui/main_window.py',
    details:
      'Adjusted RoundedRoot window control offsets and raised the top content margin in init_ui from 20px to 42px for clear vertical separation above the header row.',
  },
  {
    id: 3,
    title: 'Toggle switch focus outline clipped on the left',
    files: 'ui/main_window.py',
    details:
      'Added explicit horizontal padding in SwitchCheckBox and ToggleSwitch paint geometries and size hints so the focus ring stays inside widget bounds.',
  },
  {
    id: 4,
    title: 'Long theme names cut off in Client Theme dropdown',
    files: 'ui/main_window.py',
    details:
      'Measured widest item width via QFontMetrics in DropdownPopup, added screen-right clamping, and updated CustomDropdown.paintEvent to right-elide long names with full tooltips.',
  },
  {
    id: 5,
    title: 'Accounts table bleed-through on fast tab switching',
    files: 'ui/main_window.py · core/theme_manager.py',
    details:
      'Removed QGraphicsOpacityEffect fade transitions on tab and Settings page switches and forced opaque backgrounds on SettingsTable widgets, headers, and corner sections.',
  },
  {
    id: 6,
    title: 'Native white OS titlebars & dialog widget theme cascade',
    files: 'ui/main_window.py · core/theme_manager.py',
    details:
      'Scoped FramelessDialog title bar and body stylesheets so QLineEdit, PillButton, and PlayButton keep full theme fills/borders, and converted all popups to frameless dialogs.',
  },
  {
    id: 7,
    title: 'Edit existing instances & General Settings clipping',
    files: 'core/instance_manager.py · ui/main_window.py',
    details:
      'Added EditInstanceDialog and InstanceManager.update_instance, increased main window height to 668px, and wrapped General Settings in a transparent QScrollArea.',
  },
  {
    id: 8,
    title: 'Rebrand from Launcher to LowCore Client',
    files: 'ui/main_window.py · core/discord_rpc.py · core/i18n.py',
    details:
      'Replaced user-facing LowCore Launcher titles, tray labels, update prompts, proxy notices, and Discord RPC text with LowCore Client across English, Arabic, and German.',
  },
  {
    id: 9,
    title: 'Left dashboard drawer (3-bar menu) & top-right Settings gear',
    files: 'ui/main_window.py',
    details:
      'Replaced the horizontal tab bar with an animated left SideNavDrawer toggled by a 3-horizontal-bar HeaderIconButton, and placed a quick Settings gear icon button in the top-right header next to Kill Minecraft.',
  },
  {
    id: 10,
    title: '3D Minecraft Block showcase card, expanded dashboard & vector icons',
    files: 'ui/main_window.py · core/instance_manager.py',
    details:
      'Fixed the isometric right-face cube projection across all 14 blocks, restored the Play-tab active instance showcase card without a Change Block button (kept in the 3-dots menu and New/Edit dialogs), expanded the left dashboard drawer with Instances, Accounts, Experimental, Updates, and Quick Actions, and replaced all OS emojis with crisp vector icons.',
  },
  {
    id: 11,
    title: 'Redesigned Settings menu & spacious instance names',
    files: 'ui/main_window.py',
    details:
      'Replaced the cramped 140px Settings sidebar and narrow 4-column table with a top horizontal SettingsTabBar and full-width section cards across all 7 subpages. Replaced table rows with 68px SettingsInstanceCard and 64px SettingsAccountCard rows (with 3D block pedestals/skin avatars, full-width names, metadata subtitles, and inline vector action buttons), widened the main window to 760px, expanded the Play instance selector stretch, and widened the Content Browser target dropdown to 280px.',
  },
  {
    id: 12,
    title: 'Account name visibility, Play↔Settings sync, SpinBox boxes & flash popups',
    files: 'ui/main_window.py · core/theme_manager.py',
    details:
      'Fixed SettingsAccountCard lbl_name QSizePolicy (Preferred instead of Ignored next to addStretch) so usernames are always visible; added bidirectional active-state sync between Play dropdowns and Settings Account/Instance cards; hid QSpinBox stepper buttons (NoButtons + QSS) to eliminate the two black boxes on Width, Height, and Proxy Port; parented all card/header child badges and buttons before setVisible() and updated account switching in place so unparented top-level OS windows never flash at startup or when switching accounts.',
  },
  {
    id: 13,
    title: 'Low-RAM memory footprint optimization (66 MB -> 57.8 MB initial pass)',
    files: 'ui/main_window.py',
    details:
      'Added OS heap compaction & Windows working-set trimming after startup, dialog close, minimize, hide-to-tray, game launch, and idle ticks; deferred heavy imports (psutil, VersionDownloader, OptimizationEngine, GameLauncher, ModrinthService, JavaManager, importer, updater, DiscordRPC); lazy-loaded Leclerc assets; capped QPixmapCache, ICON_CACHE, block preview cache, threadpools, and console log buffers.',
  },
  {
    id: 14,
    title: 'Deeper RAM reduction (<30–40 MB target) & Play -> Content Browser instance sync',
    files: 'ui/main_window.py · core/avatar_service.py · core/instance_manager.py',
    details:
      'Fixed 64-bit Windows ctypes HANDLE/BOOL return types in _trim_process_memory (HeapCompact, SetProcessWorkingSetSizeEx, K32EmptyWorkingSet, ucrtbase _heapmin) so working-set trimming actually works on x64 Windows; removed startup requests/urllib3/ssl/OpenSSL loading via lazy imports (AuthService, AvatarService, InstanceManager) and a 48h local Mojang versions_cache.json; replaced 31 header letter widgets with 2 hit-tested ClickableTextLabel widgets; lazy-built all 7 Settings subpages on first visit with modal dialog deleteLater() + post-update/RPC trim; and blocked signals in refresh_instances() while updating browser_target_inst in on_instance_changed() so Play tab instance selections always sync to Content Browser.',
  },
];

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  return `${(bytes / 1024).toFixed(1)} KB`;
}

export default function App() {
  const [activeTab, setActiveTab] = useState<'mod' | 'files' | 'fixes' | 'install'>('mod');
  const [selectedId, setSelectedId] = useState<string>(FIXED_FILES[0].id);
  const [fileContents, setFileContents] = useState<Record<string, string>>({});
  const [loadingId, setLoadingId] = useState<string | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const selectedFile = useMemo(
    () => FIXED_FILES.find((f) => f.id === selectedId) ?? FIXED_FILES[0],
    [selectedId]
  );

  useEffect(() => {
    if (fileContents[selectedFile.id] !== undefined) {
      setLoadError(null);
      return;
    }

    let cancelled = false;
    setLoadingId(selectedFile.id);
    setLoadError(null);

    fetch(selectedFile.downloadUrl)
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        return res.text();
      })
      .then((text) => {
        if (!cancelled) {
          setFileContents((prev) => ({ ...prev, [selectedFile.id]: text }));
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setLoadError(err instanceof Error ? err.message : 'Unable to load file');
        }
      })
      .finally(() => {
        if (!cancelled) setLoadingId(null);
      });

    return () => {
      cancelled = true;
    };
  }, [selectedFile, fileContents]);

  const currentText = fileContents[selectedFile.id] ?? '';

  const filteredLines = useMemo(() => {
    if (!currentText) return [];
    const lines = currentText.split('\n');
    const q = searchQuery.trim().toLowerCase();
    if (!q) {
      return lines.map((line, index) => ({ num: index + 1, text: line }));
    }
    return lines
      .map((line, index) => ({ num: index + 1, text: line }))
      .filter((entry) => entry.text.toLowerCase().includes(q));
  }, [currentText, searchQuery]);

  const totalLineCount = useMemo(
    () => (currentText ? currentText.split('\n').length : 0),
    [currentText]
  );

  async function handleCopyFile() {
    if (!currentText) return;
    try {
      await navigator.clipboard.writeText(currentText);
      setCopiedId(selectedFile.id);
      window.setTimeout(() => setCopiedId(null), 1800);
    } catch {
      // Clipboard blocked in restricted contexts; Download button remains available.
    }
  }

  return (
    <div className="min-h-screen bg-[#111214] text-[#F1F3F5] flex flex-col">
      {/* Top Navigation Bar */}
      <header className="border-b border-[#26282E] bg-[#16171A] px-6 py-3.5">
        <div className="max-w-[1360px] mx-auto flex items-center justify-between gap-8">
          <span className="text-base font-bold tracking-tight text-white whitespace-nowrap shrink-0">
            LowCore Client
          </span>

          <nav className="flex items-center gap-6 text-sm font-medium">
            <button
              type="button"
              onClick={() => setActiveTab('mod')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'mod'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Fabric 1.21.11 Mod
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('files')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'files'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Fixed Files
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('fixes')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'fixes'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Resolved Issues
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('install')}
              className={`whitespace-nowrap shrink-0 transition-colors cursor-pointer pb-0.5 border-b-2 ${
                activeTab === 'install'
                  ? 'text-white border-[#FF8822]'
                  : 'text-[#9BA1AE] border-transparent hover:text-white'
              }`}
            >
              Install Guide
            </button>
          </nav>

          <div className="flex items-center gap-2.5 shrink-0">
            <a
              href="/downloads/lowcore-1.21.11-upgraded.zip"
              download="lowcore-1.21.11-upgraded.zip"
              className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-[#FF8822] hover:bg-[#FF9940] text-[#111214] text-xs font-bold whitespace-nowrap shrink-0 transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FF8822]"
            >
              <FolderArchive className="w-4 h-4" />
              <span>Download 1.21.11 Mod (.zip)</span>
            </a>
            <a
              href="/downloads/lowcore_fixed.zip"
              download="lowcore_fixed.zip"
              className="inline-flex items-center gap-2 px-3.5 py-2 rounded-lg border border-[#2C2F37] bg-[#1E2026] hover:border-[#FF8822] text-white text-xs font-semibold whitespace-nowrap shrink-0 transition-colors"
            >
              <FolderArchive className="w-4 h-4 text-[#9BA1AE]" />
              <span>Launcher (.zip)</span>
            </a>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="flex-1 max-w-[1360px] w-full mx-auto px-6 py-6">
        {activeTab === 'mod' && (
          <div className="space-y-5">
            <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-6 flex flex-wrap items-center justify-between gap-4">
              <div>
                <h1 className="text-lg font-bold text-white">
                  LowCore 2.0 — Fabric 1.21.11 Mod Project
                </h1>
                <p className="mt-1 text-sm text-[#9BA1AE] max-w-2xl">
                  Standalone Java 21 + Gradle 9.8.2 Fabric project (36 Java classes, 14 mixins, 30 audited modules, 14 themes, embedded fonts &amp; shaders) with full FPS optimization engine and redesigned glass UI.
                </p>
              </div>
              <a
                href="/downloads/lowcore-1.21.11-upgraded.zip"
                download="lowcore-1.21.11-upgraded.zip"
                className="inline-flex items-center gap-2 px-5 py-2.5 rounded-lg bg-[#FF8822] hover:bg-[#FF9940] text-[#111214] text-sm font-bold whitespace-nowrap shrink-0 transition-colors"
              >
                <Download className="w-4 h-4" />
                <span>Download Mod Project (.zip)</span>
              </a>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">FPS &amp; Engine Optimizations</h2>
                <ul className="space-y-1.5 text-xs text-[#C7CCD6] list-disc list-inside">
                  <li><strong className="text-white">FastMath LUT:</strong> Compact 16 KB L1-cached 4096-entry sin/cos lookup table via <code className="text-[#FF8822]">MathHelperMixin</code>.</li>
                  <li><strong className="text-white">Entity Culling:</strong> Distance + frustum culling (<code className="text-[#FF8822]">EntityRendererMixin</code>), keeping players, bosses, glowing &amp; named entities visible.</li>
                  <li><strong className="text-white">Particle Cap:</strong> Rolling 250ms burst limiter (<code className="text-[#FF8822]">ParticleManagerMixin</code>).</li>
                  <li><strong className="text-white">Render Optimizer &amp; Vignette Skip:</strong> Disables vignette overdraw, entity shadows, and optional distance fog.</li>
                  <li><strong className="text-white">Unfocused FPS Cap + MemOpt:</strong> Cuts background FPS cleanly via <code className="text-[#FF8822]">InactivityFpsLimiterMixin</code> &amp; cooldown-guarded heap trims, plus 1-click <strong className="text-white">Max FPS</strong> preset.</li>
                </ul>
              </div>

              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">100% Redesigned Glass UI</h2>
                <ul className="space-y-1.5 text-xs text-[#C7CCD6] list-disc list-inside">
                  <li>Clean dark/light glass cards, animated hover &amp; toggle switches, live FPS readout, and module search + favorites pinning.</li>
                  <li>Redesigned HUD cards with soft corners and vertical accent stripe indicator.</li>
                  <li>Interactive HSV + Alpha color picker with live hex input &amp; preset swatches.</li>
                  <li>Snap-to-grid HUD Layout Editor (scroll to resize, right-click to toggle, center crosshair guides).</li>
                  <li>Local PNG/GIF animated Capes view with drag-and-drop import &amp; 14 selectable themes.</li>
                </ul>
              </div>

              <div className="border border-[#26282E] bg-[#16171A] rounded-xl p-5 space-y-2.5">
                <h2 className="text-sm font-bold text-white">How to Compile the .jar</h2>
                <ol className="space-y-2 text-xs text-[#C7CCD6] list-decimal list-inside">
                  <li>Extract <code className="text-[#FF8822]">lowcore-1.21.11-upgraded.zip</code>.</li>
                  <li>
                    <strong className="text-white">Zero-install GitHub Build:</strong> Push the folder to GitHub, open the <strong className="text-white">Actions</strong> tab, run <strong className="text-white">Build LowCore 1.21.11 Jar</strong>, and download the compiled <code className="text-[#FF8822]">lowcore-2.0.0.jar</code> artifact.
                  </li>
                  <li>
                    <strong className="text-white">Local Build:</strong> With JDK 21 + Gradle 9.8.2 installed, run <code className="px-1.5 py-0.5 rounded bg-[#111214] text-white">gradle build</code> and grab <code className="text-[#FF8822]">build/libs/lowcore-2.0.0.jar</code>.
                  </li>
                </ol>
              </div>
            </div>
          </div>
        )}
        {activeTab === 'files' && (
          <div className="grid grid-cols-1 lg:grid-cols-[290px_1fr] gap-5 items-start">
            {/* Left File Sidebar */}
            <aside className="border border-[#26282E] bg-[#16171A] rounded-xl overflow-hidden">
              <div className="px-4 py-3 border-b border-[#26282E] flex items-center justify-between">
                <h2 className="text-xs font-semibold uppercase tracking-wider text-[#9BA1AE]">
                  Updated Modules
                </h2>
                <span className="text-xs font-mono tabular-nums text-[#9BA1AE]">
                  {FIXED_FILES.length} files
                </span>
              </div>

              <div className="divide-y divide-[#26282E]">
                {FIXED_FILES.map((file) => {
                  const isActive = file.id === selectedFile.id;
                  return (
                    <div
                      key={file.id}
                      className={`p-3.5 transition-colors ${
                        isActive ? 'bg-[#1F2127]' : 'hover:bg-[#1A1C21]'
                      }`}
                    >
                      <button
                        type="button"
                        onClick={() => {
                          setSelectedId(file.id);
                          setSearchQuery('');
                        }}
                        className="w-full text-left cursor-pointer"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="inline-flex items-center gap-2 font-mono text-xs font-semibold text-white truncate">
                            <FileCode2
                              className={`w-4 h-4 shrink-0 ${
                                isActive ? 'text-[#FF8822]' : 'text-[#9BA1AE]'
                              }`}
                            />
                            <span className="truncate">{file.path}</span>
                          </span>
                          <span className="text-[11px] font-mono tabular-nums text-[#9BA1AE] shrink-0">
                            {formatBytes(file.bytes)}
                          </span>
                        </div>
                        <p className="mt-1.5 text-xs text-[#9BA1AE] leading-relaxed">
                          {file.summary}
                        </p>
                      </button>

                      <div className="mt-2.5 flex items-center justify-end">
                        <a
                          href={file.downloadUrl}
                          download={file.filename}
                          className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-md border border-[#2C2F37] bg-[#111214] hover:border-[#FF8822] text-xs font-medium text-[#E2E5EB] hover:text-white whitespace-nowrap shrink-0 transition-colors"
                        >
                          <Download className="w-3.5 h-3.5" />
                          <span>Download {file.filename}</span>
                        </a>
                      </div>
                    </div>
                  );
                })}
              </div>
            </aside>

            {/* Right Source Code Viewer */}
            <section className="border border-[#26282E] bg-[#16171A] rounded-xl overflow-hidden flex flex-col min-w-0">
              <div className="px-4 py-3 border-b border-[#26282E] flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-3 min-w-0">
                  <span className="font-mono text-sm font-semibold text-white truncate">
                    {selectedFile.path}
                  </span>
                  <span className="text-xs text-[#9BA1AE] font-mono tabular-nums whitespace-nowrap shrink-0">
                    {totalLineCount > 0
                      ? `${totalLineCount.toLocaleString()} lines · ${formatBytes(selectedFile.bytes)}`
                      : formatBytes(selectedFile.bytes)}
                  </span>
                </div>

                <div className="flex items-center gap-2 shrink-0">
                  <div className="relative">
                    <Search className="w-3.5 h-3.5 text-[#9BA1AE] absolute left-2.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                    <input
                      type="text"
                      value={searchQuery}
                      onChange={(e) => setSearchQuery(e.target.value)}
                      placeholder="Filter lines..."
                      aria-label="Filter lines in file"
                      className="pl-8 pr-3 py-1.5 w-44 sm:w-56 rounded-lg bg-[#111214] border border-[#2C2F37] focus:border-[#FF8822] focus:outline-none text-xs text-white placeholder-[#6B7280]"
                    />
                  </div>

                  <button
                    type="button"
                    onClick={handleCopyFile}
                    disabled={!currentText}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-[#2C2F37] bg-[#111214] hover:border-[#424754] disabled:opacity-50 text-xs font-medium text-[#E2E5EB] whitespace-nowrap shrink-0 cursor-pointer transition-colors"
                  >
                    {copiedId === selectedFile.id ? (
                      <>
                        <Check className="w-3.5 h-3.5 text-emerald-400" />
                        <span>Copied</span>
                      </>
                    ) : (
                      <>
                        <Copy className="w-3.5 h-3.5" />
                        <span>Copy File</span>
                      </>
                    )}
                  </button>

                  <a
                    href={selectedFile.downloadUrl}
                    download={selectedFile.filename}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#23262E] hover:bg-[#2E323D] text-xs font-semibold text-white whitespace-nowrap shrink-0 transition-colors"
                  >
                    <Download className="w-3.5 h-3.5" />
                    <span>Download</span>
                  </a>
                </div>
              </div>

              <div className="bg-[#111214] h-[68vh] overflow-auto">
                {loadingId === selectedFile.id && (
                  <div className="p-6 text-xs font-mono text-[#9BA1AE]">
                    Loading {selectedFile.path}...
                  </div>
                )}

                {loadError && (
                  <div className="p-6 text-xs text-red-400">
                    Failed to load file preview ({loadError}). You can still use the Download buttons above.
                  </div>
                )}

                {!loadingId && !loadError && filteredLines.length === 0 && (
                  <div className="p-6 text-xs text-[#9BA1AE]">
                    No lines matched &ldquo;{searchQuery}&rdquo;.
                  </div>
                )}

                {!loadingId && !loadError && filteredLines.length > 0 && (
                  <table className="w-full border-collapse font-mono text-[12px] leading-5">
                    <tbody>
                      {filteredLines.slice(0, 2500).map((entry) => (
                        <tr key={entry.num} className="hover:bg-[#181A1F]">
                          <td className="select-none text-right pr-4 pl-4 py-0.5 text-[#5E6573] tabular-nums w-14 border-r border-[#1F2127] align-top">
                            {entry.num}
                          </td>
                          <td className="pl-4 pr-4 py-0.5 text-[#E4E7EC] whitespace-pre">
                            {entry.text || ' '}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}

                {filteredLines.length > 2500 && (
                  <div className="px-4 py-3 border-t border-[#26282E] text-xs text-[#9BA1AE] bg-[#16171A]">
                    Showing first 2,500 matching lines in browser preview. Use &ldquo;Filter lines...&rdquo;, &ldquo;Copy File&rdquo;, or &ldquo;Download&rdquo; for the full {totalLineCount.toLocaleString()}-line file.
                  </div>
                )}
              </div>
            </section>
          </div>
        )}

        {activeTab === 'fixes' && (
          <div className="border border-[#26282E] bg-[#16171A] rounded-xl overflow-hidden">
            <div className="px-5 py-4 border-b border-[#26282E] flex items-center justify-between">
              <h1 className="text-base font-semibold text-white">
                Resolved Issues &amp; Rebrand
              </h1>
              <span className="text-xs text-[#9BA1AE] font-mono tabular-nums">
                {RESOLVED_ISSUES.length} / {RESOLVED_ISSUES.length} completed
              </span>
            </div>
            <div className="divide-y divide-[#26282E]">
              {RESOLVED_ISSUES.map((issue) => (
                <div
                  key={issue.id}
                  className="px-5 py-4 grid grid-cols-1 md:grid-cols-[44px_260px_1fr] gap-3 items-start"
                >
                  <span className="font-mono text-xs font-semibold text-[#FF8822] tabular-nums">
                    {String(issue.id).padStart(2, '0')}.
                  </span>
                  <div>
                    <div className="text-sm font-semibold text-white">
                      {issue.title}
                    </div>
                    <div className="mt-1 font-mono text-xs text-[#9BA1AE]">
                      {issue.files}
                    </div>
                  </div>
                  <p className="text-sm text-[#C7CCD6] leading-relaxed">
                    {issue.details}
                  </p>
                </div>
              ))}
            </div>
          </div>
        )}

        {activeTab === 'install' && (
          <div className="max-w-3xl border border-[#26282E] bg-[#16171A] rounded-xl p-6 space-y-5">
            <h1 className="text-lg font-semibold text-white">
              How to Apply the Fixed Files
            </h1>
            <ol className="space-y-4 text-sm text-[#D1D5DB] leading-relaxed list-decimal list-inside">
              <li>
                Click <strong className="text-white">Download All (.zip)</strong> in the top bar (or download the six `.py` files individually from the Fixed Files tab).
              </li>
              <li>
                Extract and overwrite the six matching files inside your LowCore Client project folder:
                <ul className="mt-2 ml-5 space-y-1 font-mono text-xs text-[#FF8822] list-disc">
                  <li>ui/main_window.py</li>
                  <li>core/avatar_service.py</li>
                  <li>core/instance_manager.py</li>
                  <li>core/theme_manager.py</li>
                  <li>core/discord_rpc.py</li>
                  <li>core/i18n.py</li>
                </ul>
              </li>
              <li>
                Keep all existing files (`main.py`, `core/auth_service.py`, `core/config.py`, `core/horizon_bridge.py`, `assets/`, etc.) unchanged and launch with <code className="px-1.5 py-0.5 rounded bg-[#111214] text-xs text-white">python main.py</code>.
              </li>
            </ol>
          </div>
        )}
      </main>
    </div>
  );
}
