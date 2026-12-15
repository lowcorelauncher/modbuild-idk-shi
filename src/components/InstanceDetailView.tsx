import React, { useState } from 'react';
import {
  ArrowLeft,
  CalendarDays,
  ChevronLeft,
  ChevronRight,
  Clock,
  Copy,
  FolderOpen,
  Globe,
  Play,
  Plus,
  ShieldAlert,
  Timer,
  Trash2,
  Zap,
} from 'lucide-react';
import { LauncherInstance, formatMinutes } from '../data/launcherData';
import { EmeraldBarChart } from './AnalyticsCharts';

type DetailSubTab = 'overview' | 'mods' | 'shaders' | 'resourcepacks' | 'logs' | 'settings';

interface InstanceDetailViewProps {
  instance: LauncherInstance;
  launchingId: string | null;
  onBack: () => void;
  onLaunch: (inst: LauncherInstance) => void;
  onOptimize: (inst: LauncherInstance) => void;
  onToggleInstalledItem: (
    instId: string,
    kind: 'mods' | 'shaders' | 'resourcePacks',
    itemId: string
  ) => void;
  onRemoveInstalledItem: (
    instId: string,
    kind: 'mods' | 'shaders' | 'resourcePacks',
    itemId: string
  ) => void;
  onUpdateInstanceSettings: (
    instId: string,
    patch: Partial<Pick<LauncherInstance, 'ramMb' | 'safeMultiplayer' | 'lowEndBoost' | 'javaVersion'>>
  ) => void;
  onDeleteInstance: (instId: string) => void;
  onOpenModHub: () => void;
  onNotify: (msg: string) => void;
}

export const InstanceDetailView: React.FC<InstanceDetailViewProps> = ({
  instance,
  launchingId,
  onBack,
  onLaunch,
  onOptimize,
  onToggleInstalledItem,
  onRemoveInstalledItem,
  onUpdateInstanceSettings,
  onDeleteInstance,
  onOpenModHub,
  onNotify,
}) => {
  const [subTab, setSubTab] = useState<DetailSubTab>('overview');
  const [activityMode, setActivityMode] = useState<'day' | 'hour'>('day');
  const [trendRange, setTrendRange] = useState<'2W' | '1M' | '3M'>('2W');
  const [trendOffset, setTrendOffset] = useState(0);
  const [logFilter, setLogFilter] = useState('');

  const { analytics } = instance;
  const avgMinutes = analytics.sessions > 0 ? Math.round(analytics.totalMinutes / analytics.sessions) : 0;
  const isLaunching = launchingId === instance.id;

  const peakDay = analytics.byDay.reduce(
    (best, cur) => (cur.minutes > best.minutes ? cur : best),
    analytics.byDay[0]
  );

  const trendData =
    trendRange === '2W'
      ? analytics.trend2W
      : trendRange === '1M'
        ? analytics.trend1M
        : analytics.trend3M;

  const trendTotal = trendData.reduce((acc, d) => acc + d.minutes, 0);

  const subTabs: { id: DetailSubTab; label: string; count?: number }[] = [
    { id: 'overview', label: 'Overview' },
    { id: 'mods', label: 'Mods', count: instance.mods.length },
    { id: 'shaders', label: 'Shaders', count: instance.shaders.length },
    { id: 'resourcepacks', label: 'Resource Packs', count: instance.resourcePacks.length },
    { id: 'logs', label: 'Logs' },
    { id: 'settings', label: 'Settings' },
  ];

  const renderPackList = (
    kind: 'mods' | 'shaders' | 'resourcePacks',
    emptyLabel: string
  ) => {
    const items = instance[kind];
    return (
      <div className="rounded-[12px] bg-[#121721] border border-[#1F2937] overflow-hidden">
        <div className="px-5 py-3.5 border-b border-[#1F2937] flex items-center justify-between gap-3">
          <div className="text-sm font-bold text-white">
            {items.length} installed {kind === 'resourcePacks' ? 'resource packs' : kind}
          </div>
          {kind === 'mods' && (
            <button
              type="button"
              onClick={onOpenModHub}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#161D29] hover:bg-[#1E293B] border border-[#1F2937] text-xs font-semibold text-[var(--lc-accent)] cursor-pointer transition-colors"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>Browse Mod Hub</span>
            </button>
          )}
        </div>
        {items.length === 0 ? (
          <div className="p-8 text-center text-sm text-[#94A3B8]">{emptyLabel}</div>
        ) : (
          <div className="divide-y divide-[#1F2937]">
            {items.map((item) => (
              <div
                key={item.id}
                className="px-5 py-3.5 flex items-center justify-between gap-4 hover:bg-[#161E2B]/60 transition-colors"
              >
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="text-sm font-semibold text-white truncate">{item.name}</span>
                    <span className="text-xs font-mono text-[#64748B] truncate">{item.version}</span>
                    {item.bundled && (
                      <span className="text-[11px] font-medium text-[var(--lc-accent)]">· Bundled</span>
                    )}
                    {item.serverRisk && (
                      <span className="inline-flex items-center gap-1 text-[11px] font-medium text-amber-400">
                        <ShieldAlert className="w-3 h-3" />
                        Server-sensitive
                      </span>
                    )}
                  </div>
                  <div className="text-xs text-[#64748B] mt-0.5 truncate">
                    by {item.author} · <span className="font-mono">{item.fileName}</span>
                  </div>
                </div>

                <div className="flex items-center gap-3 shrink-0">
                  <button
                    type="button"
                    onClick={() => onToggleInstalledItem(instance.id, kind, item.id)}
                    className={`px-3 py-1 rounded-md text-xs font-semibold border transition-colors cursor-pointer ${
                      item.enabled
                        ? 'bg-[#10B981]/15 border-[#10B981]/40 text-[#34D399]'
                        : 'bg-[#0D1117] border-[#1F2937] text-[#64748B]'
                    }`}
                  >
                    {item.enabled ? 'Enabled' : 'Disabled'}
                  </button>
                  <button
                    type="button"
                    onClick={() => onRemoveInstalledItem(instance.id, kind, item.id)}
                    aria-label={`Remove ${item.name}`}
                    className="p-1.5 rounded-md text-[#64748B] hover:text-rose-400 hover:bg-rose-500/10 transition-colors cursor-pointer"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>
    );
  };

  return (
    <div className="flex-1 overflow-y-auto">
      {/* Subtle Top Artwork Header Scrim */}
      <div className="relative px-10 pt-6 pb-5 border-b border-[#1F2937]/80 overflow-hidden">
        <img
          src={instance.artwork}
          alt=""
          referrerPolicy="no-referrer"
          className="absolute inset-0 w-full h-full object-cover opacity-20 pointer-events-none select-none"
        />
        <div
          className="absolute inset-0 pointer-events-none"
          style={{
            background:
              'linear-gradient(180deg, rgba(9,12,16,0.55) 0%, var(--lc-bg, #090C10) 100%)',
          }}
        />

        <div className="relative z-10">
          <button
            type="button"
            onClick={onBack}
            className="inline-flex items-center gap-1.5 text-xs font-medium text-[#94A3B8] hover:text-white transition-colors cursor-pointer mb-3"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            <span>Back to Instances</span>
          </button>

          <div className="flex flex-wrap items-start justify-between gap-4">
            <div className="max-w-2xl">
              <h1 className="text-3xl font-extrabold tracking-tight text-white">
                {instance.name}
              </h1>
              <p className="mt-1.5 text-sm text-[#94A3B8] leading-relaxed">
                {instance.description}
              </p>
            </div>

            <div className="flex items-center gap-2.5 shrink-0">
              <button
                type="button"
                onClick={() =>
                  onNotify(`Opened ~/.lowcoreclient/instances/${instance.id}/`)
                }
                title="Open instance folder"
                className="h-[42px] px-3.5 inline-flex items-center gap-2 rounded-lg bg-[#121721]/90 hover:bg-[#1B2433] border border-[#1F2937] text-xs font-semibold text-[#CBD5E1] hover:text-white transition-colors cursor-pointer whitespace-nowrap"
              >
                <FolderOpen className="w-4 h-4" />
                <span>Folder</span>
              </button>

              <button
                type="button"
                onClick={() => onOptimize(instance)}
                title="1-Click Optimize FPS"
                className="h-[42px] px-4 inline-flex items-center gap-2 rounded-lg bg-[#121721]/90 hover:bg-[#1B2433] border border-[#1F2937] hover:border-[var(--lc-accent)]/70 text-xs font-bold text-white transition-colors cursor-pointer whitespace-nowrap"
              >
                <Zap className="w-4 h-4 text-[var(--lc-accent)]" />
                <span>Optimize FPS</span>
              </button>

              <button
                type="button"
                onClick={() => onLaunch(instance)}
                disabled={isLaunching}
                className="h-[42px] px-6 inline-flex items-center gap-2 rounded-lg text-sm font-bold text-[#04130D] cursor-pointer transition-opacity whitespace-nowrap disabled:opacity-70"
                style={{
                  background:
                    'linear-gradient(95deg, var(--lc-accent, #10B981) 0%, var(--lc-accent-2, #06B6D4) 100%)',
                }}
              >
                <Play className="w-4 h-4 fill-current" />
                <span>{isLaunching ? 'Launching...' : 'Launch'}</span>
              </button>
            </div>
          </div>

          {/* Clean Sub-Navigation Bar */}
          <div className="mt-6 flex items-center gap-1 overflow-x-auto rounded-[10px] bg-[#121721]/85 border border-[#1F2937] px-2">
            {subTabs.map((t) => {
              const active = subTab === t.id;
              return (
                <button
                  key={t.id}
                  type="button"
                  onClick={() => setSubTab(t.id)}
                  className={`relative px-3.5 py-3 text-xs font-semibold whitespace-nowrap shrink-0 transition-colors cursor-pointer ${
                    active ? 'text-white' : 'text-[#94A3B8] hover:text-white'
                  }`}
                >
                  <span>{t.label}</span>
                  {t.count !== undefined && (
                    <span className="ml-1.5 font-mono text-[11px] text-[#64748B]">
                      {t.count}
                    </span>
                  )}
                  {active && (
                    <span className="absolute inset-x-3 bottom-0 h-[2px] rounded-full bg-[var(--lc-accent)]" />
                  )}
                </button>
              );
            })}
          </div>
        </div>
      </div>

      {/* Sub-Tab Content */}
      <div className="px-10 py-6 space-y-6">
        {subTab === 'overview' && (
          <>
            <div>
              <h2 className="text-lg font-bold text-white">Overview</h2>
              <p className="text-xs text-[#94A3B8] mt-0.5">
                Play history &amp; performance metrics for {instance.name}
              </p>
            </div>

            {/* 5-Card Horizontal KPI Summary Row */}
            <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-3.5">
              {[
                { label: 'Total Playtime', value: formatMinutes(analytics.totalMinutes), Icon: Clock },
                { label: 'Sessions', value: String(analytics.sessions), Icon: Play },
                { label: 'Avg / Session', value: formatMinutes(avgMinutes), Icon: Timer },
                { label: 'Active Days', value: String(analytics.activeDays), Icon: CalendarDays },
                { label: 'Servers Joined', value: String(analytics.serversJoined), Icon: Globe },
              ].map(({ label, value, Icon }) => (
                <div
                  key={label}
                  className="rounded-[12px] bg-[#121721] border border-[#1F2937] p-4 flex flex-col gap-2.5"
                >
                  <div className="flex items-center gap-2 text-xs text-[#94A3B8]">
                    <Icon className="w-3.5 h-3.5 text-[var(--lc-accent)] shrink-0" />
                    <span className="truncate">{label}</span>
                  </div>
                  <div className="text-2xl font-extrabold font-mono tabular-nums text-white tracking-tight">
                    {value}
                  </div>
                </div>
              ))}
            </div>

            {/* 2-Column Analytics Section */}
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              {/* Left Chart: Activity by Day / Hour */}
              <div className="rounded-[12px] bg-[#121721] border border-[#1F2937] p-5 flex flex-col gap-4">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <h3 className="text-sm font-bold text-white">Activity by Day / Hour</h3>
                    <p className="text-xs text-[#94A3B8] mt-0.5">
                      Most active on {peakDay.label} · {formatMinutes(peakDay.minutes)}
                    </p>
                  </div>
                  <div className="inline-flex items-center p-0.5 rounded-lg bg-[#0D1117] border border-[#1F2937]">
                    {(['day', 'hour'] as const).map((mode) => (
                      <button
                        key={mode}
                        type="button"
                        onClick={() => setActivityMode(mode)}
                        className={`px-2.5 py-1 rounded-md text-xs font-semibold capitalize transition-colors cursor-pointer ${
                          activityMode === mode
                            ? 'bg-[#161D29] text-white'
                            : 'text-[#64748B] hover:text-white'
                        }`}
                      >
                        {mode}
                      </button>
                    ))}
                  </div>
                </div>
                <EmeraldBarChart
                  data={activityMode === 'day' ? analytics.byDay : analytics.byHour}
                />
              </div>

              {/* Right Chart: Playtime Trend (2W / 1M / 3M) */}
              <div className="rounded-[12px] bg-[#121721] border border-[#1F2937] p-5 flex flex-col gap-4">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <h3 className="text-sm font-bold text-white">Playtime Trend</h3>
                    <p className="text-xs text-[#94A3B8] mt-0.5 font-mono tabular-nums">
                      {formatMinutes(trendTotal)} total ·{' '}
                      {trendOffset === 0 ? 'Current window' : `${Math.abs(trendOffset)} period(s) ago`}
                    </p>
                  </div>
                  <div className="flex items-center gap-1.5">
                    <div className="inline-flex items-center rounded-lg bg-[#0D1117] border border-[#1F2937] p-0.5">
                      <button
                        type="button"
                        onClick={() => setTrendOffset((o) => Math.max(-4, o - 1))}
                        aria-label="Previous period"
                        className="p-1 text-[#94A3B8] hover:text-white cursor-pointer"
                      >
                        <ChevronLeft className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={() => setTrendOffset((o) => Math.min(0, o + 1))}
                        disabled={trendOffset === 0}
                        aria-label="Next period"
                        className="p-1 text-[#94A3B8] hover:text-white disabled:opacity-40 cursor-pointer"
                      >
                        <ChevronRight className="w-3.5 h-3.5" />
                      </button>
                    </div>
                    <div className="inline-flex items-center p-0.5 rounded-lg bg-[#0D1117] border border-[#1F2937]">
                      {(['2W', '1M', '3M'] as const).map((r) => (
                        <button
                          key={r}
                          type="button"
                          onClick={() => {
                            setTrendRange(r);
                            setTrendOffset(0);
                          }}
                          className={`px-2.5 py-1 rounded-md text-xs font-mono font-semibold transition-colors cursor-pointer ${
                            trendRange === r
                              ? 'bg-[#161D29] text-white'
                              : 'text-[#64748B] hover:text-white'
                          }`}
                        >
                          {r}
                        </button>
                      ))}
                    </div>
                  </div>
                </div>
                <EmeraldBarChart data={trendData} />
              </div>
            </div>
          </>
        )}

        {subTab === 'mods' &&
          renderPackList('mods', 'No mods installed yet. Browse Mod Hub to add optimization or QoL mods.')}

        {subTab === 'shaders' &&
          renderPackList('shaders', 'No shader packs installed in shaderpacks/.')}

        {subTab === 'resourcepacks' &&
          renderPackList('resourcePacks', 'No resource packs installed in resourcepacks/.')}

        {subTab === 'logs' && (
          <div className="rounded-[12px] bg-[#121721] border border-[#1F2937] overflow-hidden">
            <div className="px-4 py-3 border-b border-[#1F2937] flex flex-wrap items-center justify-between gap-3">
              <input
                type="text"
                value={logFilter}
                onChange={(e) => setLogFilter(e.target.value)}
                placeholder="Filter latest.log lines..."
                className="px-3 py-1.5 rounded-lg bg-[#0D1117] border border-[#1F2937] focus:border-[var(--lc-accent)] text-xs text-white placeholder-[#64748B] outline-none w-64"
              />
              <button
                type="button"
                onClick={() => {
                  navigator.clipboard?.writeText(instance.logs.join('\n'));
                  onNotify('Copied latest.log tail to clipboard.');
                }}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#161D29] hover:bg-[#1E293B] border border-[#1F2937] text-xs font-semibold text-[#CBD5E1] cursor-pointer"
              >
                <Copy className="w-3.5 h-3.5" />
                <span>Copy Log</span>
              </button>
            </div>
            <pre className="p-4 text-xs font-mono text-[#CBD5E1] leading-relaxed overflow-x-auto max-h-[340px]">
              {instance.logs
                .filter((line) => !logFilter.trim() || line.toLowerCase().includes(logFilter.toLowerCase()))
                .join('\n') || 'No matching log lines.'}
            </pre>
          </div>
        )}

        {subTab === 'settings' && (
          <div className="rounded-[12px] bg-[#121721] border border-[#1F2937] p-6 max-w-2xl space-y-5">
            <div>
              <h3 className="text-base font-bold text-white">Instance Performance &amp; Runtime</h3>
              <p className="text-xs text-[#94A3B8] mt-0.5">
                Tune JVM heap allocation and safety controls specifically for {instance.name}.
              </p>
            </div>

            <div className="space-y-2">
              <div className="flex items-center justify-between text-xs">
                <span className="text-[#CBD5E1] font-medium">Allocated JVM Memory</span>
                <span className="font-mono font-bold text-[var(--lc-accent)] tabular-nums">
                  {instance.ramMb} MB ({(instance.ramMb / 1024).toFixed(1)} GB)
                </span>
              </div>
              <input
                type="range"
                min={1024}
                max={12288}
                step={512}
                value={instance.ramMb}
                onChange={(e) =>
                  onUpdateInstanceSettings(instance.id, { ramMb: Number(e.target.value) })
                }
                className="w-full accent-[#10B981] cursor-pointer"
              />
            </div>

            <div className="flex items-center justify-between pt-3 border-t border-[#1F2937]">
              <div>
                <div className="text-sm font-semibold text-white">Safe Multiplayer Mode</div>
                <div className="text-xs text-[#94A3B8]">
                  Warn before installing tick, physics, or packet-modifying optimization mods.
                </div>
              </div>
              <button
                type="button"
                onClick={() =>
                  onUpdateInstanceSettings(instance.id, {
                    safeMultiplayer: !instance.safeMultiplayer,
                  })
                }
                className={`px-3.5 py-1.5 rounded-lg text-xs font-semibold border cursor-pointer transition-colors ${
                  instance.safeMultiplayer
                    ? 'bg-[#10B981]/20 border-[#10B981]/50 text-[#34D399]'
                    : 'bg-[#0D1117] border-[#1F2937] text-[#94A3B8]'
                }`}
              >
                {instance.safeMultiplayer ? 'Enabled' : 'Disabled'}
              </button>
            </div>

            <div className="flex items-center justify-between pt-3 border-t border-[#1F2937]">
              <div>
                <div className="text-sm font-semibold text-white">Low-End GPU &amp; GC Flags</div>
                <div className="text-xs text-[#94A3B8]">
                  Apply tuned G1GC pauses and entity-distance caps for integrated graphics.
                </div>
              </div>
              <button
                type="button"
                onClick={() =>
                  onUpdateInstanceSettings(instance.id, {
                    lowEndBoost: !instance.lowEndBoost,
                  })
                }
                className={`px-3.5 py-1.5 rounded-lg text-xs font-semibold border cursor-pointer transition-colors ${
                  instance.lowEndBoost
                    ? 'bg-[#10B981]/20 border-[#10B981]/50 text-[#34D399]'
                    : 'bg-[#0D1117] border-[#1F2937] text-[#94A3B8]'
                }`}
              >
                {instance.lowEndBoost ? 'Enabled' : 'Disabled'}
              </button>
            </div>

            <div className="pt-4 border-t border-[#1F2937] flex justify-end">
              <button
                type="button"
                onClick={() => onDeleteInstance(instance.id)}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-rose-500/10 hover:bg-rose-500/20 border border-rose-500/30 text-xs font-semibold text-rose-300 cursor-pointer transition-colors"
              >
                <Trash2 className="w-3.5 h-3.5" />
                <span>Delete Instance</span>
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
