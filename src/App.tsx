import React, { useEffect, useMemo, useState } from 'react';
import { Bell, Maximize2, Minimize2, Minus, Settings, X } from 'lucide-react';
import {
  ARTWORK_POOL,
  AccountProfile,
  DEFAULT_AVATAR,
  INITIAL_ACCOUNTS,
  INITIAL_INSTANCES,
  LauncherInstance,
  ModHubEntry,
  ModLoader,
  THEME_PRESETS,
} from './data/launcherData';
import { HomeView } from './components/HomeView';
import { InstancesView } from './components/InstancesView';
import { InstanceDetailView } from './components/InstanceDetailView';
import { ModHubView } from './components/ModHubView';
import { StoreView } from './components/StoreView';
import {
  AccountModal,
  GlobalStatsView,
  NewInstanceModal,
  NotificationsPopover,
  ServerRiskModal,
  SettingsModal,
} from './components/LauncherOverlays';
import { LagSlayerBurstEvent, LagSlayerOverlay } from './components/LagSlayerOverlay';

type PrimaryView = 'home' | 'instances' | 'detail' | 'modhub' | 'stats' | 'store';

export default function App() {
  const [view, setView] = useState<PrimaryView>('home');
  const [instances, setInstances] = useState<LauncherInstance[]>(INITIAL_INSTANCES);
  const [selectedId, setSelectedId] = useState<string>(() => {
    try {
      const saved = window.localStorage.getItem('lowcore_selected_instance_id');
      if (saved && INITIAL_INSTANCES.some((i) => i.id === saved)) {
        return saved;
      }
    } catch {
      // ignore storage access issues
    }
    return INITIAL_INSTANCES[0].id;
  });
  const [modHubTargetId, setModHubTargetId] = useState<string>(selectedId);

  useEffect(() => {
    try {
      window.localStorage.setItem('lowcore_selected_instance_id', selectedId);
    } catch {
      // ignore storage access issues
    }
  }, [selectedId]);

  const [accounts, setAccounts] = useState<AccountProfile[]>(INITIAL_ACCOUNTS);
  const [activeAccountId, setActiveAccountId] = useState<string>(INITIAL_ACCOUNTS[0].id);

  const [themeId, setThemeId] = useState<string>('obsidian');
  const [globalRamMb, setGlobalRamMb] = useState<number>(4096);
  const [launchBehavior, setLaunchBehavior] = useState<'minimize_to_tray' | 'auto_close' | 'keep_open'>(
    'minimize_to_tray'
  );

  const [launchingId, setLaunchingId] = useState<string | null>(null);
  const [minimizedToTray, setMinimizedToTray] = useState(false);
  const [isMaximized, setIsMaximized] = useState(true);

  const [showSettings, setShowSettings] = useState(false);
  const [showAccounts, setShowAccounts] = useState(false);
  const [showNotifs, setShowNotifs] = useState(false);
  const [showNewInstance, setShowNewInstance] = useState(false);
  const [pendingRiskMod, setPendingRiskMod] = useState<{ instId: string; mod: ModHubEntry } | null>(null);
  const [toast, setToast] = useState<string>('');
  const [lagBurst, setLagBurst] = useState<LagSlayerBurstEvent | null>(null);

  const [notifications, setNotifications] = useState([
    {
      id: 'n1',
      text: 'LowCore v1.3.5 active — Safe Multiplayer Mode protects against flagged anticheat mods.',
      time: 'Just now',
    },
    {
      id: 'n2',
      text: 'Low-memory mode active: off-screen view textures are purged automatically on tab switch.',
      time: '2m ago',
    },
  ]);

  const activeTheme = useMemo(
    () => THEME_PRESETS.find((t) => t.id === themeId) ?? THEME_PRESETS[0],
    [themeId]
  );

  const selectedInstance = useMemo(
    () => instances.find((i) => i.id === selectedId) ?? instances[0],
    [instances, selectedId]
  );

  const activeAccount = useMemo(
    () => accounts.find((a) => a.id === activeAccountId) ?? accounts[0],
    [accounts, activeAccountId]
  );

  const pushToast = (msg: string) => {
    setToast(msg);
    setNotifications((prev) => [
      { id: `n_${Date.now()}`, text: msg, time: 'Just now' },
      ...prev.slice(0, 9),
    ]);
    window.setTimeout(() => {
      setToast((cur) => (cur === msg ? '' : cur));
    }, 3600);
  };

  const triggerLagSlayer = (mode: 'launch' | 'optimize', subtitle: string) => {
    setLagBurst({
      id: Date.now() + Math.random(),
      mode,
      subtitle,
    });
  };

  const handleOptimize = (inst: LauncherInstance) => {
    triggerLagSlayer('optimize', `LAG ELIMINATED  •  ${inst.name.toUpperCase()} OPTIMIZED`);
    setInstances((prev) =>
      prev.map((item) =>
        item.id === inst.id
          ? {
              ...item,
              lowEndBoost: true,
              logs: [
                ...item.logs,
                `[${new Date().toTimeString().slice(0, 8)}] [LowCore/OPT]: Applied 1-Click FPS optimization suite to ${inst.name}.`,
              ],
            }
          : item
      )
    );
    pushToast(`Optimized ${inst.name} — Safe Multiplayer FPS mods & JVM tuning active!`);
  };

  const handleLaunch = (inst: LauncherInstance) => {
    if (launchingId) return;
    setLaunchingId(inst.id);
    triggerLagSlayer('launch', `LAG DESTROYED  •  LAUNCHING ${inst.version}`);
    pushToast(
      `Launching ${inst.name} (${inst.ramMb} MB RAM, ${inst.javaVersion}) as ${activeAccount.username}...`
    );

    window.setTimeout(() => {
      setLaunchingId(null);
      setInstances((prev) =>
        prev.map((item) =>
          item.id === inst.id
            ? {
                ...item,
                analytics: {
                  ...item.analytics,
                  sessions: item.analytics.sessions + 1,
                  totalMinutes: item.analytics.totalMinutes + 15,
                },
                logs: [
                  ...item.logs,
                  `[${new Date().toTimeString().slice(0, 8)}] [LowCore/INFO]: Launched ${inst.name} for ${activeAccount.username} — launcher RAM released.`,
                ],
              }
            : item
        )
      );
      if (launchBehavior === 'minimize_to_tray') {
        setMinimizedToTray(true);
      } else if (launchBehavior === 'auto_close') {
        setMinimizedToTray(true);
        pushToast('Auto-closed launcher window to free 100% RAM for Minecraft.');
      } else {
        pushToast(`${inst.name} is running.`);
      }
    }, 1100);
  };

  const handleChangeVersion = (instId: string, newVersion: string) => {
    setInstances((prev) =>
      prev.map((i) =>
        i.id === instId
          ? { ...i, version: newVersion, name: `${newVersion} ${i.loader}` }
          : i
      )
    );
    pushToast(`Updated instance version to Minecraft ${newVersion}.`);
  };

  const handleChangeArtwork = (instId: string, dataUrl: string | null) => {
    setInstances((prev) =>
      prev.map((i) => {
        if (i.id !== instId) return i;
        if (dataUrl) {
          return { ...i, customArtwork: dataUrl, artwork: dataUrl };
        }
        const fallback =
          INITIAL_INSTANCES.find((orig) => orig.id === instId)?.artwork ??
          ARTWORK_POOL[0];
        return { ...i, customArtwork: undefined, artwork: fallback };
      })
    );
    pushToast(
      dataUrl
        ? 'Custom instance image saved!'
        : 'Reset instance image to default Minecraft artwork.'
    );
  };

  const handleCreateInstance = (name: string, version: string, loader: ModLoader) => {
    const newInst: LauncherInstance = {
      id: `inst-${Date.now()}`,
      name,
      subtitle: 'Custom LowCore Profile',
      version,
      loader,
      javaVersion: version.startsWith('1.20') || version.startsWith('1.19') ? 'Java 17' : 'Java 21',
      ramMb: globalRamMb,
      artwork: ARTWORK_POOL[instances.length % ARTWORK_POOL.length],
      tags: ['Custom', 'Low-End Boost', loader],
      description: `Isolated ${loader} ${version} profile with Safe Multiplayer defaults and lean JVM memory settings.`,
      safeMultiplayer: true,
      lowEndBoost: true,
      mods:
        loader === 'Fabric'
          ? [
              {
                id: 'fabric-api',
                name: 'Fabric API',
                version: `0.115+${version}`,
                author: 'modmuss50',
                fileName: `fabric-api-${version}.jar`,
                enabled: true,
                bundled: true,
              },
              {
                id: 'sodium',
                name: 'Sodium',
                version: `0.6.9+${version}`,
                author: 'jellysquid3',
                fileName: `sodium-${version}.jar`,
                enabled: true,
                bundled: true,
              },
            ]
          : [],
      shaders: [],
      resourcePacks: [],
      logs: [`[LowCore/INFO]: Created instance "${name}" (${loader} ${version})`],
      analytics: {
        totalMinutes: 0,
        sessions: 0,
        activeDays: 0,
        serversJoined: 0,
        byDay: ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'].map((label) => ({
          label,
          minutes: 0,
        })),
        byHour: ['08h', '10h', '12h', '14h', '16h', '18h', '20h', '22h'].map((label) => ({
          label,
          minutes: 0,
        })),
        trend2W: Array.from({ length: 14 }, (_, idx) => ({
          label: `D${idx + 1}`,
          minutes: 0,
        })),
        trend1M: ['W1', 'W2', 'W3', 'W4'].map((label) => ({ label, minutes: 0 })),
        trend3M: ['Sep', 'Oct', 'Nov'].map((label) => ({ label, minutes: 0 })),
      },
    };
    setInstances((prev) => [newInst, ...prev]);
    setSelectedId(newInst.id);
    setModHubTargetId(newInst.id);
    pushToast(`Created instance "${name}".`);
  };

  const commitInstallMod = (instId: string, mod: ModHubEntry) => {
    setInstances((prev) =>
      prev.map((inst) => {
        if (inst.id !== instId) return inst;
        if (inst.mods.some((m) => m.id === mod.id)) return inst;
        return {
          ...inst,
          mods: [
            ...inst.mods,
            {
              id: mod.id,
              name: mod.title,
              version: `latest+${inst.version}`,
              author: mod.author,
              fileName: `${mod.slug}-${inst.version}.jar`,
              enabled: true,
              serverRisk: mod.serverRiskReason,
            },
          ],
        };
      })
    );
    pushToast(`Installed ${mod.title} into instance.`);
  };

  const handleRequestInstallMod = (instId: string, mod: ModHubEntry) => {
    const inst = instances.find((i) => i.id === instId);
    if (mod.serverRiskReason && inst?.safeMultiplayer) {
      setPendingRiskMod({ instId, mod });
      return;
    }
    commitInstallMod(instId, mod);
  };

  const handleToggleInstalledItem = (
    instId: string,
    kind: 'mods' | 'shaders' | 'resourcePacks',
    itemId: string
  ) => {
    setInstances((prev) =>
      prev.map((inst) =>
        inst.id !== instId
          ? inst
          : {
              ...inst,
              [kind]: inst[kind].map((it) =>
                it.id === itemId ? { ...it, enabled: !it.enabled } : it
              ),
            }
      )
    );
  };

  const handleRemoveInstalledItem = (
    instId: string,
    kind: 'mods' | 'shaders' | 'resourcePacks',
    itemId: string
  ) => {
    setInstances((prev) =>
      prev.map((inst) =>
        inst.id !== instId
          ? inst
          : {
              ...inst,
              [kind]: inst[kind].filter((it) => it.id !== itemId),
            }
      )
    );
    pushToast('Removed item from instance.');
  };

  const handleUpdateInstanceSettings = (
    instId: string,
    patch: Partial<Pick<LauncherInstance, 'ramMb' | 'safeMultiplayer' | 'lowEndBoost' | 'javaVersion'>>
  ) => {
    setInstances((prev) =>
      prev.map((inst) => (inst.id === instId ? { ...inst, ...patch } : inst))
    );
  };

  const handleDeleteInstance = (instId: string) => {
    if (instances.length <= 1) {
      pushToast('Keep at least one active instance in LowCore.');
      return;
    }
    const next = instances.filter((i) => i.id !== instId);
    setInstances(next);
    setSelectedId(next[0].id);
    setModHubTargetId(next[0].id);
    setView('instances');
    pushToast('Instance deleted.');
  };

  const handleAddOfflineAccount = (username: string) => {
    const acc: AccountProfile = {
      id: `off_${Date.now()}`,
      username,
      type: 'Cracked',
      avatar: DEFAULT_AVATAR,
    };
    setAccounts((prev) => [...prev, acc]);
    setActiveAccountId(acc.id);
    pushToast(`Switched active account to ${username} (Cracked).`);
  };

  const navItems: { id: PrimaryView; label: string }[] = [
    { id: 'home', label: 'Home' },
    { id: 'instances', label: 'Instances' },
    { id: 'modhub', label: 'Mod Hub' },
    { id: 'stats', label: 'Stats' },
    { id: 'store', label: 'Store & PRO' },
  ];

  const themeStyle = {
    '--lc-bg': activeTheme.bg,
    '--lc-card': activeTheme.card,
    '--lc-border': activeTheme.border,
    '--lc-accent': activeTheme.accent,
    '--lc-accent-2': activeTheme.accent2,
  } as React.CSSProperties;

  if (minimizedToTray) {
    return (
      <div
        style={themeStyle}
        className="min-h-screen w-full bg-[var(--lc-bg)] flex items-center justify-center p-6"
      >
        <div className="max-w-md w-full rounded-[14px] bg-[#121721] border border-[#1F2937] p-6 text-center space-y-4">
          <div className="text-xs font-mono uppercase tracking-widest text-[var(--lc-accent)]">
            System Tray Mode Active
          </div>
          <h1 className="text-xl font-extrabold text-white">LowCore Minimized to Free RAM</h1>
          <p className="text-xs text-[#94A3B8] leading-relaxed">
            UI pixmap cache was released so Minecraft gets maximum memory on low-end hardware.
          </p>
          <button
            type="button"
            onClick={() => setMinimizedToTray(false)}
            className="px-5 py-2.5 rounded-lg text-sm font-bold text-[#04130D] cursor-pointer"
            style={{
              background:
                'linear-gradient(95deg, var(--lc-accent, #10B981), var(--lc-accent-2, #06B6D4))',
            }}
          >
            Restore LowCore Launcher
          </button>
        </div>
      </div>
    );
  }

  return (
    <div
      style={themeStyle}
      className={`min-h-screen w-full bg-[var(--lc-bg)] text-[#F8FAFC] flex flex-col ${
        isMaximized ? '' : 'p-5 items-center justify-center'
      }`}
    >
      <div
        className={`w-full flex flex-col bg-[var(--lc-bg)] overflow-hidden ${
          isMaximized
            ? 'min-h-screen'
            : 'max-w-[1320px] min-h-[760px] rounded-[16px] border border-[#1F2937] shadow-2xl'
        }`}
      >
        {/* Custom Frameless Desktop Title Bar */}
        <header className="h-[58px] px-5 bg-[var(--lc-bg)]/95 backdrop-blur-md border-b border-[#1F2937] flex items-center justify-between gap-6 shrink-0 z-30">
          {/* Left: Geometric LOWCORE wordmark */}
          <button
            type="button"
            onClick={() => setView('home')}
            className="flex items-center gap-2.5 text-left whitespace-nowrap shrink-0 cursor-pointer group"
          >
            <svg
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              aria-hidden="true"
              className="shrink-0"
            >
              <path
                d="M12 2L21 7V17L12 22L3 17V7L12 2Z"
                stroke="url(#lcBrandGrad)"
                strokeWidth="2.2"
                strokeLinejoin="round"
              />
              <path
                d="M8.5 8.5V15.5H15.5"
                stroke="url(#lcBrandGrad)"
                strokeWidth="2.4"
                strokeLinecap="round"
                strokeLinejoin="round"
              />
              <defs>
                <linearGradient id="lcBrandGrad" x1="3" y1="2" x2="21" y2="22">
                  <stop stopColor="#10B981" />
                  <stop offset="1" stopColor="#06B6D4" />
                </linearGradient>
              </defs>
            </svg>
            <span className="text-[15px] font-extrabold tracking-[0.22em] text-white">
              LOWCORE
            </span>
          </button>

          {/* Center: Clean Underlined Navigation Tabs */}
          <nav className="flex items-center gap-1 sm:gap-2 h-full" aria-label="Primary navigation">
            {navItems.map((item) => {
              const active =
                view === item.id || (view === 'detail' && item.id === 'instances');
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => setView(item.id)}
                  className={`relative h-full px-3.5 text-sm font-semibold whitespace-nowrap shrink-0 transition-colors cursor-pointer ${
                    active ? 'text-white' : 'text-[#94A3B8] hover:text-white'
                  }`}
                >
                  {item.label}
                  {active && (
                    <span
                      className="absolute inset-x-3 bottom-0 h-[2px] rounded-full"
                      style={{
                        background:
                          'linear-gradient(90deg, var(--lc-accent, #10B981), var(--lc-accent-2, #06B6D4))',
                      }}
                    />
                  )}
                </button>
              );
            })}
          </nav>

          {/* Right: Notifications, Settings, Player Profile Chip, Minimal Window Controls */}
          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={() => setShowNotifs((v) => !v)}
              aria-label="Notifications"
              title="Notifications & Changelog"
              className="w-8 h-8 inline-flex items-center justify-center rounded-lg text-[#94A3B8] hover:text-white hover:bg-[#121721] transition-colors cursor-pointer"
            >
              <Bell className="w-4 h-4" />
            </button>

            <button
              type="button"
              onClick={() => setShowSettings(true)}
              aria-label="Settings"
              title="Settings & Downloads"
              className="w-8 h-8 inline-flex items-center justify-center rounded-lg text-[#94A3B8] hover:text-white hover:bg-[#121721] transition-colors cursor-pointer"
            >
              <Settings className="w-4 h-4" />
            </button>

            {/* Player Profile Chip */}
            <button
              type="button"
              onClick={() => setShowAccounts(true)}
              className="ml-1 mr-2 inline-flex items-center gap-2 pl-1.5 pr-3 py-1 rounded-lg bg-[#121721] hover:bg-[#192231] border border-[#1F2937] hover:border-[var(--lc-accent)]/50 transition-colors cursor-pointer whitespace-nowrap shrink-0"
            >
              <img
                src={activeAccount.avatar}
                alt={activeAccount.username}
                referrerPolicy="no-referrer"
                className="w-6 h-6 rounded-[5px] object-cover border border-[#1F2937]"
              />
              <span className="hidden md:inline text-xs font-semibold text-white">
                {activeAccount.username}
              </span>
              <span className="hidden lg:inline text-[11px] text-[var(--lc-accent)] font-medium">
                · {activeAccount.type}
              </span>
            </button>

            {/* Minimal Custom Desktop Window Controls */}
            <div className="hidden sm:flex items-center gap-0.5 pl-1 border-l border-[#1F2937]">
              <button
                type="button"
                onClick={() => setMinimizedToTray(true)}
                aria-label="Minimize to tray"
                title="Minimize to tray"
                className="w-8 h-8 inline-flex items-center justify-center rounded-md text-[#94A3B8] hover:text-white hover:bg-[#121721] transition-colors cursor-pointer"
              >
                <Minus className="w-3.5 h-3.5" />
              </button>
              <button
                type="button"
                onClick={() => setIsMaximized((m) => !m)}
                aria-label={isMaximized ? 'Restore window' : 'Maximize window'}
                title={isMaximized ? 'Windowed preview' : 'Full-screen preview'}
                className="w-8 h-8 inline-flex items-center justify-center rounded-md text-[#94A3B8] hover:text-white hover:bg-[#121721] transition-colors cursor-pointer"
              >
                {isMaximized ? (
                  <Minimize2 className="w-3.5 h-3.5" />
                ) : (
                  <Maximize2 className="w-3.5 h-3.5" />
                )}
              </button>
              <button
                type="button"
                onClick={() => setMinimizedToTray(true)}
                aria-label="Close to tray"
                title="Close to tray"
                className="w-8 h-8 inline-flex items-center justify-center rounded-md text-[#94A3B8] hover:text-white hover:bg-rose-600/80 transition-colors cursor-pointer"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>
          </div>
        </header>

        {/* Active Screen Viewport */}
        <main className="flex-1 flex flex-col min-h-0">
          {view === 'home' && (
            <HomeView
              instances={instances}
              selectedInstance={selectedInstance}
              launchingId={launchingId}
              onSelectInstance={(id) => {
                setSelectedId(id);
                setModHubTargetId(id);
              }}
              onLaunch={handleLaunch}
              onOptimize={handleOptimize}
              onConfigure={(inst) => {
                setSelectedId(inst.id);
                setView('detail');
              }}
              onOpenAllInstances={() => setView('instances')}
            />
          )}

          {view === 'instances' && (
            <InstancesView
              instances={instances}
              selectedInstance={selectedInstance}
              launchingId={launchingId}
              onBackHome={() => setView('home')}
              onSelectInstance={(id) => {
                setSelectedId(id);
                setModHubTargetId(id);
              }}
              onChangeVersion={handleChangeVersion}
              onChangeArtwork={handleChangeArtwork}
              onOpenFolder={(inst, folderLabel) =>
                pushToast(`Opened ${folderLabel} folder for ${inst.name}.`)
              }
              onLaunch={handleLaunch}
              onOptimize={handleOptimize}
              onConfigure={(inst) => {
                setSelectedId(inst.id);
                setView('detail');
              }}
              onOpenCreateModal={() => setShowNewInstance(true)}
            />
          )}

          {view === 'detail' && (
            <InstanceDetailView
              instance={selectedInstance}
              launchingId={launchingId}
              onBack={() => setView('instances')}
              onLaunch={handleLaunch}
              onOptimize={handleOptimize}
              onToggleInstalledItem={handleToggleInstalledItem}
              onRemoveInstalledItem={handleRemoveInstalledItem}
              onUpdateInstanceSettings={handleUpdateInstanceSettings}
              onDeleteInstance={handleDeleteInstance}
              onOpenModHub={() => {
                setModHubTargetId(selectedInstance.id);
                setView('modhub');
              }}
              onNotify={pushToast}
            />
          )}

          {view === 'modhub' && (
            <ModHubView
              instances={instances}
              targetInstanceId={modHubTargetId}
              onSelectTargetInstance={setModHubTargetId}
              onBack={() => setView('instances')}
              onRequestInstallMod={handleRequestInstallMod}
              onRemoveMod={(instId, modId) =>
                handleRemoveInstalledItem(instId, 'mods', modId)
              }
            />
          )}

          {view === 'stats' && (
            <GlobalStatsView
              instances={instances}
              onOpenInstance={(inst) => {
                setSelectedId(inst.id);
                setView('detail');
              }}
            />
          )}

          {view === 'store' && (
            <StoreView
              activeUsername={activeAccount.username}
              onNotify={pushToast}
            />
          )}
        </main>
      </div>

      {/* Non-intrusive Feedback Toast */}
      {toast && (
        <div className="fixed bottom-5 right-5 z-50 px-4 py-2.5 rounded-lg bg-[#121721] border border-[var(--lc-accent)]/50 text-xs font-medium text-white shadow-xl">
          {toast}
        </div>
      )}

      {/* Overlays & Modals */}
      <NotificationsPopover
        open={showNotifs}
        items={notifications}
        onClear={() => setNotifications([])}
        onClose={() => setShowNotifs(false)}
      />

      <SettingsModal
        open={showSettings}
        themeId={themeId}
        onSelectTheme={setThemeId}
        globalRamMb={globalRamMb}
        onChangeGlobalRam={setGlobalRamMb}
        launchBehavior={launchBehavior}
        onChangeLaunchBehavior={setLaunchBehavior}
        onClose={() => setShowSettings(false)}
      />

      <AccountModal
        open={showAccounts}
        accounts={accounts}
        activeAccountId={activeAccountId}
        onSelectAccount={(id) => {
          setActiveAccountId(id);
          setShowAccounts(false);
        }}
        onAddOfflineAccount={handleAddOfflineAccount}
        onClose={() => setShowAccounts(false)}
      />

      <NewInstanceModal
        open={showNewInstance}
        onCreate={handleCreateInstance}
        onClose={() => setShowNewInstance(false)}
      />

      <ServerRiskModal
        pending={pendingRiskMod}
        onCancel={() => setPendingRiskMod(null)}
        onConfirm={() => {
          if (pendingRiskMod) {
            commitInstallMod(pendingRiskMod.instId, pendingRiskMod.mod);
          }
          setPendingRiskMod(null);
        }}
      />

      <LagSlayerOverlay
        burst={lagBurst}
        accentHex={activeTheme.accent}
        onComplete={(id) => setLagBurst((cur) => (cur && cur.id === id ? null : cur))}
      />
    </div>
  );
}
