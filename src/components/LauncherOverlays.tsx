import React, { useState } from 'react';
import {
  Bell,
  CalendarDays,
  Check,
  Clock,
  Download,
  Globe,
  Play,
  Plus,
  ShieldAlert,
  Timer,
  UserPlus,
  X,
} from 'lucide-react';
import {
  AccountProfile,
  LOWCORE_CHANGELOG,
  LauncherInstance,
  MC_VERSION_OPTIONS,
  ModHubEntry,
  ModLoader,
  THEME_PRESETS,
  formatMinutes,
} from '../data/launcherData';
import { EmeraldBarChart } from './AnalyticsCharts';

/* -------------------------------------------------------------------------- */
/* Global Stats View                                                          */
/* -------------------------------------------------------------------------- */

export const GlobalStatsView: React.FC<{
  instances: LauncherInstance[];
  onOpenInstance: (inst: LauncherInstance) => void;
}> = ({ instances, onOpenInstance }) => {
  const totalMinutes = instances.reduce((s, i) => s + i.analytics.totalMinutes, 0);
  const totalSessions = instances.reduce((s, i) => s + i.analytics.sessions, 0);
  const avgSession = totalSessions > 0 ? Math.round(totalMinutes / totalSessions) : 0;
  const activeDays = Math.max(...instances.map((i) => i.analytics.activeDays), 0);
  const serversJoined = instances.reduce((s, i) => s + i.analytics.serversJoined, 0);

  const combinedDays = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'].map((label, idx) => ({
    label,
    minutes: instances.reduce((s, inst) => s + (inst.analytics.byDay[idx]?.minutes ?? 0), 0),
  }));

  return (
    <div className="flex-1 overflow-y-auto px-10 py-6 space-y-6">
      <div>
        <h1 className="text-3xl font-extrabold tracking-tight text-white">Playtime Analytics</h1>
        <p className="mt-1 text-sm text-[#94A3B8]">
          Aggregate session history across all {instances.length} LowCore instances.
        </p>
      </div>

      <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-3.5">
        {[
          { label: 'Total Playtime', value: formatMinutes(totalMinutes), Icon: Clock },
          { label: 'Sessions', value: String(totalSessions), Icon: Play },
          { label: 'Avg / Session', value: formatMinutes(avgSession), Icon: Timer },
          { label: 'Active Days', value: String(activeDays), Icon: CalendarDays },
          { label: 'Servers Joined', value: String(serversJoined), Icon: Globe },
        ].map(({ label, value, Icon }) => (
          <div
            key={label}
            className="rounded-[12px] bg-[#121721] border border-[#1F2937] p-4 flex flex-col gap-2.5"
          >
            <div className="flex items-center gap-2 text-xs text-[#94A3B8]">
              <Icon className="w-3.5 h-3.5 text-[var(--lc-accent)]" />
              <span>{label}</span>
            </div>
            <div className="text-2xl font-extrabold font-mono tabular-nums text-white">{value}</div>
          </div>
        ))}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
        <div className="lg:col-span-7 rounded-[12px] bg-[#121721] border border-[#1F2937] p-5">
          <h2 className="text-sm font-bold text-white mb-1">Weekly Activity Across Instances</h2>
          <p className="text-xs text-[#94A3B8] mb-4">Combined minutes played by day of week</p>
          <EmeraldBarChart data={combinedDays} height={220} />
        </div>

        <div className="lg:col-span-5 rounded-[12px] bg-[#121721] border border-[#1F2937] p-5 flex flex-col">
          <h2 className="text-sm font-bold text-white mb-1">Breakdown by Instance</h2>
          <p className="text-xs text-[#94A3B8] mb-4">Select an instance to inspect detailed trends</p>
          <div className="space-y-3 flex-1">
            {instances.map((inst) => {
              const pct = totalMinutes > 0 ? Math.round((inst.analytics.totalMinutes / totalMinutes) * 100) : 0;
              return (
                <button
                  key={inst.id}
                  type="button"
                  onClick={() => onOpenInstance(inst)}
                  className="w-full text-left p-3 rounded-lg bg-[#0D1117] hover:bg-[#161E2B] border border-[#1F2937] transition-colors cursor-pointer"
                >
                  <div className="flex items-center justify-between text-xs mb-1.5">
                    <span className="font-semibold text-white">{inst.name}</span>
                    <span className="font-mono tabular-nums text-[var(--lc-accent)]">
                      {formatMinutes(inst.analytics.totalMinutes)} · {pct}%
                    </span>
                  </div>
                  <div className="h-1.5 rounded-full bg-[#1F2937] overflow-hidden">
                    <div
                      className="h-full rounded-full"
                      style={{
                        width: `${pct}%`,
                        background:
                          'linear-gradient(90deg, var(--lc-accent, #10B981), var(--lc-accent-2, #06B6D4))',
                      }}
                    />
                  </div>
                </button>
              );
            })}
          </div>
        </div>
      </div>
    </div>
  );
};

/* -------------------------------------------------------------------------- */
/* Global Settings & Desktop Bundle Download Modal                            */
/* -------------------------------------------------------------------------- */

export const SettingsModal: React.FC<{
  open: boolean;
  themeId: string;
  onSelectTheme: (id: string) => void;
  globalRamMb: number;
  onChangeGlobalRam: (mb: number) => void;
  launchBehavior: 'minimize_to_tray' | 'auto_close' | 'keep_open';
  onChangeLaunchBehavior: (v: 'minimize_to_tray' | 'auto_close' | 'keep_open') => void;
  onClose: () => void;
}> = ({
  open,
  themeId,
  onSelectTheme,
  globalRamMb,
  onChangeGlobalRam,
  launchBehavior,
  onChangeLaunchBehavior,
  onClose,
}) => {
  if (!open) return null;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="w-full max-w-xl rounded-[14px] bg-[#121721] border border-[#1F2937] shadow-2xl overflow-hidden">
        <div className="px-6 py-4 border-b border-[#1F2937] flex items-center justify-between">
          <div>
            <h2 className="text-base font-bold text-white">LowCore Settings &amp; Memory Engine</h2>
            <p className="text-xs text-[#94A3B8]">
              Engineered for ultra-low RAM overhead (&lt; 60–80 MB idle footprint)
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close settings"
            className="p-1.5 rounded-lg text-[#94A3B8] hover:text-white hover:bg-[#1E293B] cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-6 space-y-5 max-h-[75vh] overflow-y-auto">
          {/* Theme Picker */}
          <div>
            <div className="text-xs font-semibold text-[#CBD5E1] mb-2.5">Appearance Theme</div>
            <div className="grid grid-cols-2 gap-2.5">
              {THEME_PRESETS.map((preset) => {
                const active = preset.id === themeId;
                return (
                  <button
                    key={preset.id}
                    type="button"
                    onClick={() => onSelectTheme(preset.id)}
                    className={`p-3 rounded-lg border text-left flex items-center justify-between cursor-pointer transition-colors ${
                      active
                        ? 'bg-[#161F2D] border-[var(--lc-accent)]'
                        : 'bg-[#0D1117] border-[#1F2937] hover:border-[#334155]'
                    }`}
                  >
                    <div className="flex items-center gap-2.5">
                      <span
                        className="w-4 h-4 rounded-full border border-white/20"
                        style={{
                          background: `linear-gradient(135deg, ${preset.accent}, ${preset.accent2})`,
                        }}
                      />
                      <span className="text-xs font-semibold text-white">{preset.name}</span>
                    </div>
                    {active && <Check className="w-3.5 h-3.5 text-[var(--lc-accent)]" />}
                  </button>
                );
              })}
            </div>
          </div>

          {/* Default RAM */}
          <div className="space-y-2 pt-3 border-t border-[#1F2937]">
            <div className="flex items-center justify-between text-xs">
              <span className="font-semibold text-[#CBD5E1]">Default JVM Allocation</span>
              <span className="font-mono font-bold text-[var(--lc-accent)] tabular-nums">
                {globalRamMb} MB
              </span>
            </div>
            <input
              type="range"
              min={1024}
              max={12288}
              step={512}
              value={globalRamMb}
              onChange={(e) => onChangeGlobalRam(Number(e.target.value))}
              className="w-full accent-[#10B981] cursor-pointer"
            />
          </div>

          {/* Memory Release on Launch */}
          <div className="space-y-2 pt-3 border-t border-[#1F2937]">
            <div className="text-xs font-semibold text-[#CBD5E1]">
              On Minecraft Launch (Memory Release)
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
              {[
                { id: 'minimize_to_tray', label: 'Minimize to Tray', sub: 'Purges UI pixmaps' },
                { id: 'auto_close', label: 'Auto-Close', sub: 'Frees 100% RAM' },
                { id: 'keep_open', label: 'Keep Open', sub: 'Stay on desktop' },
              ].map((opt) => (
                <button
                  key={opt.id}
                  type="button"
                  onClick={() =>
                    onChangeLaunchBehavior(
                      opt.id as 'minimize_to_tray' | 'auto_close' | 'keep_open'
                    )
                  }
                  className={`p-3 rounded-lg border text-left cursor-pointer transition-colors ${
                    launchBehavior === opt.id
                      ? 'bg-[#10B981]/15 border-[#10B981]/60 text-white'
                      : 'bg-[#0D1117] border-[#1F2937] text-[#94A3B8] hover:text-white'
                  }`}
                >
                  <div className="text-xs font-bold">{opt.label}</div>
                  <div className="text-[11px] text-[#64748B] mt-0.5">{opt.sub}</div>
                </button>
              ))}
            </div>
          </div>

          {/* Full Changelog */}
          <div className="pt-4 border-t border-[#1F2937] space-y-2">
            <div className="text-xs font-semibold text-[#CBD5E1]">
              What&apos;s New in LowCore v1.3.3
            </div>
            <ul className="rounded-lg bg-[#0D1117] border border-[#1F2937] p-3.5 space-y-1.5 text-[11px] text-[#94A3B8] leading-relaxed list-disc pl-6">
              {LOWCORE_CHANGELOG.map((item, idx) => (
                <li key={idx}>{item}</li>
              ))}
            </ul>
          </div>

          {/* Download Real PyQt6 / Android Source Bundles */}
          <div className="pt-4 border-t border-[#1F2937] space-y-2.5">
            <div className="text-xs font-semibold text-[#CBD5E1]">
              Download LowCore Launcher Packages (v1.3.3)
            </div>
            <div className="flex flex-wrap gap-2.5">
              <a
                href="/downloads/lowcore_fixed.zip?v=1337"
                download="lowcore_fixed_v1337.zip"
                className="inline-flex items-center gap-2 px-3.5 py-2 rounded-lg bg-[#161D29] hover:bg-[#1E293B] border border-[#1F2937] text-xs font-semibold text-white transition-colors"
              >
                <Download className="w-3.5 h-3.5 text-[var(--lc-accent)]" />
                <span>PyQt6 Desktop Source (v1.3.3 .zip)</span>
              </a>
              <a
                href="/downloads/lowcore-android-kit.zip"
                download="lowcore-android-kit.zip"
                className="inline-flex items-center gap-2 px-3.5 py-2 rounded-lg bg-[#161D29] hover:bg-[#1E293B] border border-[#1F2937] text-xs font-semibold text-white transition-colors"
              >
                <Download className="w-3.5 h-3.5 text-[var(--lc-accent-2)]" />
                <span>Android APK Kit (.zip)</span>
              </a>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};

/* -------------------------------------------------------------------------- */
/* Account Switcher Modal                                                     */
/* -------------------------------------------------------------------------- */

export const AccountModal: React.FC<{
  open: boolean;
  accounts: AccountProfile[];
  activeAccountId: string;
  onSelectAccount: (id: string) => void;
  onAddOfflineAccount: (username: string) => void;
  onClose: () => void;
}> = ({
  open,
  accounts,
  activeAccountId,
  onSelectAccount,
  onAddOfflineAccount,
  onClose,
}) => {
  const [offlineName, setOfflineName] = useState('');
  if (!open) return null;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="w-full max-w-md rounded-[14px] bg-[#121721] border border-[#1F2937] shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-[#1F2937] flex items-center justify-between">
          <h2 className="text-base font-bold text-white">Accounts</h2>
          <button
            type="button"
            onClick={onClose}
            className="p-1 rounded-lg text-[#94A3B8] hover:text-white cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-5 space-y-4">
          <div className="space-y-2">
            {accounts.map((acc) => {
              const active = acc.id === activeAccountId;
              return (
                <button
                  key={acc.id}
                  type="button"
                  onClick={() => onSelectAccount(acc.id)}
                  className={`w-full p-3 rounded-lg border flex items-center justify-between cursor-pointer transition-colors ${
                    active
                      ? 'bg-[#10B981]/10 border-[#10B981]/50'
                      : 'bg-[#0D1117] border-[#1F2937] hover:border-[#334155]'
                  }`}
                >
                  <div className="flex items-center gap-3">
                    <img
                      src={acc.avatar}
                      alt={acc.username}
                      referrerPolicy="no-referrer"
                      className="w-8 h-8 rounded-md object-cover border border-[#1F2937]"
                    />
                    <div className="text-left">
                      <div className="text-sm font-semibold text-white">{acc.username}</div>
                      <div className="text-[11px] text-[#94A3B8]">{acc.type} Account</div>
                    </div>
                  </div>
                  {active && <Check className="w-4 h-4 text-[var(--lc-accent)]" />}
                </button>
              );
            })}
          </div>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (!offlineName.trim()) return;
              onAddOfflineAccount(offlineName.trim());
              setOfflineName('');
            }}
            className="pt-3 border-t border-[#1F2937] flex gap-2"
          >
            <input
              type="text"
              value={offlineName}
              onChange={(e) => setOfflineName(e.target.value)}
              placeholder="New cracked username..."
              className="flex-1 px-3 py-2 rounded-lg bg-[#0D1117] border border-[#1F2937] focus:border-[var(--lc-accent)] text-xs text-white placeholder-[#64748B] outline-none"
            />
            <button
              type="submit"
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-[var(--lc-accent)] text-[#04130D] text-xs font-bold cursor-pointer whitespace-nowrap"
            >
              <UserPlus className="w-3.5 h-3.5" />
              <span>Add Cracked</span>
            </button>
          </form>
        </div>
      </div>
    </div>
  );
};

/* -------------------------------------------------------------------------- */
/* New Instance Modal                                                         */
/* -------------------------------------------------------------------------- */

export const NewInstanceModal: React.FC<{
  open: boolean;
  onCreate: (name: string, version: string, loader: ModLoader) => void;
  onClose: () => void;
}> = ({ open, onCreate, onClose }) => {
  const [name, setName] = useState('');
  const [version, setVersion] = useState('1.21.4');
  const [loader, setLoader] = useState<ModLoader>('Fabric');

  if (!open) return null;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 backdrop-blur-sm p-4">
      <div className="w-full max-w-md rounded-[14px] bg-[#121721] border border-[#1F2937] shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-[#1F2937] flex items-center justify-between">
          <h2 className="text-base font-bold text-white">Create New Instance</h2>
          <button
            type="button"
            onClick={onClose}
            className="p-1 rounded-lg text-[#94A3B8] hover:text-white cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
        <form
          onSubmit={(e) => {
            e.preventDefault();
            onCreate(name.trim() || `${version} ${loader}`, version, loader);
            setName('');
            onClose();
          }}
          className="p-5 space-y-4"
        >
          <div>
            <label className="block text-xs font-medium text-[#94A3B8] mb-1.5">Instance Name</label>
            <input
              type="text"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder={`${version} ${loader}`}
              className="w-full px-3 py-2 rounded-lg bg-[#0D1117] border border-[#1F2937] focus:border-[var(--lc-accent)] text-sm text-white outline-none"
            />
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-medium text-[#94A3B8] mb-1.5">MC Version</label>
              <select
                value={version}
                onChange={(e) => setVersion(e.target.value)}
                className="w-full px-3 py-2 rounded-lg bg-[#0D1117] border border-[#1F2937] text-sm font-mono text-white outline-none"
              >
                {MC_VERSION_OPTIONS.map((v) => (
                  <option key={v} value={v}>
                    {v}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-medium text-[#94A3B8] mb-1.5">Mod Loader</label>
              <select
                value={loader}
                onChange={(e) => setLoader(e.target.value as ModLoader)}
                className="w-full px-3 py-2 rounded-lg bg-[#0D1117] border border-[#1F2937] text-sm text-white outline-none"
              >
                {(['Fabric', 'NeoForge', 'Forge', 'Quilt', 'Vanilla'] as ModLoader[]).map((l) => (
                  <option key={l} value={l}>
                    {l}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={onClose}
              className="px-4 py-2 rounded-lg bg-[#161D29] text-xs font-semibold text-[#CBD5E1] cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg text-xs font-bold text-[#04130D] cursor-pointer"
              style={{
                background:
                  'linear-gradient(95deg, var(--lc-accent, #10B981), var(--lc-accent-2, #06B6D4))',
              }}
            >
              <Plus className="w-3.5 h-3.5" />
              <span>Create Instance</span>
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};

/* -------------------------------------------------------------------------- */
/* Server Ban Risk Warning Modal                                              */
/* -------------------------------------------------------------------------- */

export const ServerRiskModal: React.FC<{
  pending: { instId: string; mod: ModHubEntry } | null;
  onCancel: () => void;
  onConfirm: () => void;
}> = ({ pending, onCancel, onConfirm }) => {
  if (!pending) return null;
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4">
      <div className="w-full max-w-md rounded-[14px] bg-[#121721] border border-amber-500/40 shadow-2xl p-6 space-y-4">
        <div className="flex items-start gap-3">
          <div className="p-2 rounded-lg bg-amber-500/15 text-amber-400 shrink-0">
            <ShieldAlert className="w-5 h-5" />
          </div>
          <div>
            <h3 className="text-base font-bold text-white">Server Ban Risk Warning</h3>
            <p className="text-xs text-[#94A3B8] mt-1">
              <strong className="text-white">{pending.mod.title}</strong> may trigger anticheats or be
              disallowed on competitive multiplayer servers.
            </p>
          </div>
        </div>

        <div className="p-3.5 rounded-lg bg-[#0D1117] border border-[#1F2937] text-xs text-[#CBD5E1] leading-relaxed">
          {pending.mod.serverRiskReason}
        </div>

        <div className="flex items-center justify-end gap-2.5 pt-1">
          <button
            type="button"
            onClick={onCancel}
            className="px-4 py-2 rounded-lg bg-[#161D29] hover:bg-[#1E293B] border border-[#1F2937] text-xs font-semibold text-white cursor-pointer"
          >
            Cancel
          </button>
          <button
            type="button"
            onClick={onConfirm}
            className="px-4 py-2 rounded-lg bg-amber-500 hover:bg-amber-400 text-xs font-bold text-[#111214] cursor-pointer"
          >
            Install Anyway (Accept Risk)
          </button>
        </div>
      </div>
    </div>
  );
};

/* -------------------------------------------------------------------------- */
/* Notifications Popover                                                      */
/* -------------------------------------------------------------------------- */

export const NotificationsPopover: React.FC<{
  open: boolean;
  items: { id: string; text: string; time: string }[];
  onClear: () => void;
  onClose: () => void;
}> = ({ open, items, onClear, onClose }) => {
  if (!open) return null;
  return (
    <div className="fixed top-[62px] right-24 z-50 w-80 rounded-[12px] bg-[#121721] border border-[#1F2937] shadow-2xl overflow-hidden">
      <div className="px-4 py-3 border-b border-[#1F2937] flex items-center justify-between">
        <div className="flex items-center gap-2 text-xs font-bold text-white">
          <Bell className="w-3.5 h-3.5 text-[var(--lc-accent)]" />
          <span>Notifications</span>
        </div>
        <div className="flex items-center gap-2">
          {items.length > 0 && (
            <button
              type="button"
              onClick={onClear}
              className="text-[11px] text-[#94A3B8] hover:text-white cursor-pointer"
            >
              Clear
            </button>
          )}
          <button
            type="button"
            onClick={onClose}
            className="text-[#94A3B8] hover:text-white cursor-pointer"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>
      <div className="max-h-44 overflow-y-auto divide-y divide-[#1F2937]">
        {items.length === 0 ? (
          <div className="p-6 text-center text-xs text-[#64748B]">All caught up.</div>
        ) : (
          items.map((n) => (
            <div key={n.id} className="px-4 py-3">
              <div className="text-xs text-[#E2E8F0] leading-relaxed">{n.text}</div>
              <div className="text-[10px] font-mono text-[#64748B] mt-1">{n.time}</div>
            </div>
          ))
        )}
      </div>
      <div className="border-t border-[#1F2937] bg-[#0D1117] px-4 py-3">
        <div className="text-[10px] font-bold uppercase tracking-wider text-[var(--lc-accent)] mb-1.5">
          What&apos;s New in LowCore v1.3.3
        </div>
        <div className="max-h-40 overflow-y-auto space-y-1.5 pr-1">
          {LOWCORE_CHANGELOG.map((line, i) => (
            <div key={i} className="text-[11px] text-[#94A3B8] leading-snug">
              • {line}
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};
