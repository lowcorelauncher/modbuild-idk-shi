import React, { useRef } from 'react';
import {
  ArrowLeft,
  ArrowRight,
  Cpu,
  FolderOpen,
  Globe,
  Image,
  ImagePlus,
  Layers,
  MemoryStick,
  Package,
  Play,
  Plus,
  RotateCcw,
  SlidersHorizontal,
  Sparkles,
  Terminal,
  Zap,
} from 'lucide-react';
import { LauncherInstance, MC_VERSION_OPTIONS } from '../data/launcherData';

interface InstancesViewProps {
  instances: LauncherInstance[];
  selectedInstance: LauncherInstance;
  launchingId: string | null;
  onBackHome: () => void;
  onSelectInstance: (id: string) => void;
  onChangeVersion: (id: string, newVersion: string) => void;
  onChangeArtwork: (id: string, dataUrl: string | null) => void;
  onOpenFolder: (inst: LauncherInstance, folderLabel: string) => void;
  onLaunch: (inst: LauncherInstance) => void;
  onOptimize: (inst: LauncherInstance) => void;
  onConfigure: (inst: LauncherInstance) => void;
  onOpenCreateModal: () => void;
}

export const InstancesView: React.FC<InstancesViewProps> = ({
  instances,
  selectedInstance,
  launchingId,
  onBackHome,
  onSelectInstance,
  onChangeVersion,
  onChangeArtwork,
  onOpenFolder,
  onLaunch,
  onOptimize,
  onConfigure,
  onOpenCreateModal,
}) => {
  const isLaunching = launchingId === selectedInstance.id;
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const totalHrs = Math.floor(selectedInstance.analytics.totalMinutes / 60);
  const remMins = selectedInstance.analytics.totalMinutes % 60;
  const playtimeText = totalHrs > 0 ? `${totalHrs}h ${remMins}m` : `${remMins}m`;
  const folderSlug = selectedInstance.name.replace(/[^a-zA-Z0-9 _-]/g, '').trim().replace(/\s+/g, '_') || selectedInstance.id;

  const quickFolders = [
    { label: 'Instance Folder', icon: FolderOpen },
    { label: 'Mods', icon: Package },
    { label: 'Worlds (Saves)', icon: Globe },
    { label: 'Resource Packs', icon: Layers },
    { label: 'Shader Packs', icon: Sparkles },
    { label: 'Screenshots', icon: Image },
    { label: 'Config', icon: SlidersHorizontal },
    { label: 'Logs', icon: Terminal },
  ];

  const handleFilePicked = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        onChangeArtwork(selectedInstance.id, reader.result);
      }
    };
    reader.readAsDataURL(file);
    e.target.value = '';
  };

  return (
    <div className="flex-1 overflow-y-auto px-8 py-4">
      {/* Compact Inline Header */}
      <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={onBackHome}
            className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg border border-white/15 text-xs font-semibold text-[#94A3B8] hover:text-white hover:border-[var(--lc-accent)] transition-colors cursor-pointer"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            <span>Back to Home</span>
          </button>
          <h1 className="text-2xl font-extrabold tracking-tight text-white">Instances</h1>
        </div>

        <button
          type="button"
          onClick={onOpenCreateModal}
          className="inline-flex items-center gap-2 px-3.5 py-2 rounded-lg bg-[#121721] hover:bg-[#1A2332] border border-white/20 hover:border-[var(--lc-accent)] text-xs font-semibold text-white transition-colors cursor-pointer whitespace-nowrap shrink-0"
        >
          <Plus className="w-4 h-4 text-[var(--lc-accent)]" />
          <span>New Instance</span>
        </button>
      </div>

      {/* Master-Detail Split Layout */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
        {/* Left Pane: 2-Column Visual Instance Cards */}
        <div className="lg:col-span-8 grid grid-cols-1 sm:grid-cols-2 gap-4">
          {instances.map((inst) => {
            const active = inst.id === selectedInstance.id;
            return (
              <button
                key={inst.id}
                type="button"
                onClick={() => onSelectInstance(inst.id)}
                className={`group relative aspect-[16/10] rounded-[12px] overflow-hidden text-left transition-all duration-150 cursor-pointer ${
                  active
                    ? 'border-2 border-[var(--lc-accent)]'
                    : 'border border-[#1F2937] hover:border-[#334155]'
                }`}
                style={
                  active
                    ? { boxShadow: '0 10px 28px -10px rgba(16, 185, 129, 0.4)' }
                    : undefined
                }
              >
                <img
                  src={inst.artwork}
                  alt={inst.name}
                  referrerPolicy="no-referrer"
                  className="w-full h-full object-cover transition-transform duration-200 group-hover:scale-[1.03]"
                />
                <div
                  className="absolute inset-0"
                  style={{
                    background:
                      'linear-gradient(180deg, rgba(9,12,16,0.08) 0%, rgba(9,12,16,0.35) 50%, rgba(9,12,16,0.94) 100%)',
                  }}
                />
                {/* Bottom-aligned title + inline bottom-right modloader pill */}
                <div className="absolute inset-x-0 bottom-0 p-4 flex items-end justify-between gap-3">
                  <div className="min-w-0">
                    <div className="text-xl font-extrabold text-white tracking-tight truncate">
                      Version {inst.version}
                    </div>
                    <div className="text-xs text-[#CBD5E1] truncate mt-0.5">
                      {inst.subtitle}
                    </div>
                  </div>
                  <span
                    className={`px-2.5 py-1 rounded-md text-[11px] font-bold tracking-wide whitespace-nowrap shrink-0 border ${
                      active
                        ? 'bg-[#10B981]/20 border-[#10B981]/50 text-[#34D399]'
                        : 'bg-[#090C10]/75 border-[#1F2937] text-[#CBD5E1]'
                    }`}
                  >
                    {inst.loader}
                  </span>
                </div>
              </button>
            );
          })}
        </div>

        {/* Right Pane: Compact Zero-Scroll Inspector Panel */}
        <aside className="lg:col-span-4 lg:sticky lg:top-4 rounded-[14px] bg-[#121721]/92 border border-white/15 p-4 flex flex-col gap-2.5">
          <input
            ref={fileInputRef}
            type="file"
            accept="image/png,image/jpeg,image/webp,image/gif"
            onChange={handleFilePicked}
            className="hidden"
          />
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            title="Click to choose a custom image for this instance"
            className="group relative h-[98px] w-full rounded-[10px] overflow-hidden border border-white/15 hover:border-[var(--lc-accent)]/70 transition-colors cursor-pointer text-left"
          >
            <img
              src={selectedInstance.artwork}
              alt={selectedInstance.name}
              referrerPolicy="no-referrer"
              className="w-full h-full object-cover transition-transform duration-200 group-hover:scale-[1.03]"
            />
            <div
              className="absolute inset-0"
              style={{
                background: 'linear-gradient(180deg, transparent 40%, rgba(18,23,33,0.9) 100%)',
              }}
            />
            <div className="absolute inset-0 bg-[#090C10]/50 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center">
              <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-[#0F172A]/90 border border-white/20 text-xs font-semibold text-white">
                <ImagePlus className="w-3.5 h-3.5 text-[var(--lc-accent)]" />
                Change Image
              </span>
            </div>
          </button>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              className="flex-1 inline-flex items-center justify-center gap-1.5 py-1.5 px-3 rounded-lg bg-white/[0.06] hover:bg-[var(--lc-accent)]/15 border border-white/20 hover:border-[var(--lc-accent)] text-xs font-semibold text-white transition-colors cursor-pointer"
            >
              <ImagePlus className="w-3.5 h-3.5 text-[var(--lc-accent)]" />
              <span>Custom Image</span>
            </button>
            {selectedInstance.customArtwork && (
              <button
                type="button"
                onClick={() => onChangeArtwork(selectedInstance.id, null)}
                className="inline-flex items-center justify-center gap-1.5 py-1.5 px-3 rounded-lg bg-white/[0.05] hover:bg-white/[0.1] border border-white/20 hover:border-[var(--lc-accent)] text-xs font-semibold text-[#CBD5E1] hover:text-white transition-colors cursor-pointer"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                <span>Reset Art</span>
              </button>
            )}
          </div>

          <div>
            <h2 className="text-lg font-extrabold text-white tracking-tight leading-snug">
              {selectedInstance.subtitle}
            </h2>
            <div className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-[11px] font-medium text-[var(--lc-accent)]">
              {selectedInstance.tags.map((tag, idx) => (
                <React.Fragment key={tag}>
                  {idx > 0 && <span className="text-[#475569]" aria-hidden="true">·</span>}
                  <span>{tag}</span>
                </React.Fragment>
              ))}
            </div>
          </div>

          {/* Quick-spec metrics */}
          <div className="grid grid-cols-3 gap-2 py-2 px-2.5 rounded-lg bg-[#0D1117]/90 border border-white/15">
            <div className="flex flex-col">
              <span className="text-[10px] text-[#64748B] flex items-center gap-1">
                <MemoryStick className="w-3 h-3" />
                RAM
              </span>
              <span className="text-xs font-mono font-semibold text-[#F8FAFC] tabular-nums">
                {selectedInstance.ramMb} MB
              </span>
            </div>
            <div className="flex flex-col">
              <span className="text-[10px] text-[#64748B] flex items-center gap-1">
                <Cpu className="w-3 h-3" />
                Runtime
              </span>
              <span className="text-xs font-mono font-semibold text-[#F8FAFC] tabular-nums">
                {selectedInstance.javaVersion}
              </span>
            </div>
            <div className="flex flex-col">
              <span className="text-[10px] text-[#64748B] flex items-center gap-1">
                <Layers className="w-3 h-3" />
                Mods
              </span>
              <span className="text-xs font-mono font-semibold text-[#F8FAFC] tabular-nums">
                {selectedInstance.mods.length} Active
              </span>
            </div>
          </div>

          {/* Version Dropdown */}
          <div className="flex items-center justify-between gap-3">
            <label htmlFor="inspector-version" className="text-xs font-medium text-[#94A3B8]">
              Version
            </label>
            <select
              id="inspector-version"
              value={selectedInstance.version}
              onChange={(e) => onChangeVersion(selectedInstance.id, e.target.value)}
              className="px-2.5 py-1 rounded-lg bg-[#0D1117] border border-white/20 hover:border-[var(--lc-accent)] focus:border-[var(--lc-accent)] text-xs font-mono text-white outline-none cursor-pointer"
            >
              {MC_VERSION_OPTIONS.map((v) => (
                <option key={v} value={v}>
                  {v}
                </option>
              ))}
            </select>
          </div>

          {/* Compact 2x2 Instance Info */}
          <div className="space-y-1">
            <div className="text-[10px] font-extrabold uppercase tracking-wider text-[#94A3B8]">
              Instance Info
            </div>
            <div className="rounded-lg bg-[#0D1117]/90 border border-white/15 px-2.5 py-2 grid grid-cols-2 gap-x-3 gap-y-1.5 text-[11px]">
              <div className="min-w-0">
                <div className="text-[10px] text-[#94A3B8]">Playtime</div>
                <div className="font-semibold text-white tabular-nums truncate">{playtimeText}</div>
              </div>
              <div className="min-w-0">
                <div className="text-[10px] text-[#94A3B8]">Sessions</div>
                <div className="font-semibold text-white tabular-nums truncate">
                  {selectedInstance.analytics.sessions} runs
                </div>
              </div>
              <div className="min-w-0">
                <div className="text-[10px] text-[#94A3B8]">Content</div>
                <div className="font-semibold text-white tabular-nums truncate">
                  {selectedInstance.resourcePacks.length} Packs · {selectedInstance.shaders.length} Shaders
                </div>
              </div>
              <div className="min-w-0">
                <div className="text-[10px] text-[#94A3B8]">Directory</div>
                <div className="font-mono text-[10px] font-semibold text-[#E2E8F0] truncate">
                  instances/{folderSlug}
                </div>
              </div>
            </div>
          </div>

          {/* Quick Folders */}
          <div className="space-y-1">
            <div className="text-[10px] font-extrabold uppercase tracking-wider text-[#94A3B8]">
              Quick Folders
            </div>
            <div className="grid grid-cols-2 gap-1.5">
              {quickFolders.map(({ label, icon: Icon }) => (
                <button
                  key={label}
                  type="button"
                  onClick={() => onOpenFolder(selectedInstance, label)}
                  className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg bg-white/[0.06] hover:bg-[var(--lc-accent)]/15 border border-white/20 hover:border-[var(--lc-accent)] text-[11px] font-semibold text-white transition-colors cursor-pointer truncate"
                >
                  <Icon className="w-3.5 h-3.5 text-[var(--lc-accent)] shrink-0" />
                  <span className="truncate">{label}</span>
                </button>
              ))}
            </div>
          </div>

          {/* Action Buttons */}
          <div className="grid grid-cols-3 gap-2 pt-1">
            <button
              type="button"
              onClick={() => onLaunch(selectedInstance)}
              disabled={isLaunching}
              className="inline-flex items-center justify-center gap-1.5 py-2 px-3 rounded-lg text-xs font-bold text-[#04130D] cursor-pointer transition-opacity whitespace-nowrap disabled:opacity-70"
              style={{
                background:
                  'linear-gradient(95deg, var(--lc-accent, #10B981) 0%, var(--lc-accent-2, #06B6D4) 100%)',
              }}
            >
              <Play className="w-3.5 h-3.5 fill-current" />
              <span>{isLaunching ? 'Launching...' : 'Launch'}</span>
            </button>

            <button
              type="button"
              onClick={() => onOptimize(selectedInstance)}
              className="inline-flex items-center justify-center gap-1.5 py-2 px-3 rounded-lg bg-white/[0.06] hover:bg-[var(--lc-accent)]/15 border border-white/20 hover:border-[var(--lc-accent)] text-xs font-bold text-white transition-colors cursor-pointer whitespace-nowrap"
            >
              <Zap className="w-3.5 h-3.5 text-[var(--lc-accent)]" />
              <span>Optimize</span>
            </button>

            <button
              type="button"
              onClick={() => onConfigure(selectedInstance)}
              className="inline-flex items-center justify-center gap-1 py-2 px-3 rounded-lg bg-white/[0.06] hover:bg-[var(--lc-accent)]/15 border border-white/20 hover:border-[var(--lc-accent)] text-xs font-semibold text-white transition-colors cursor-pointer whitespace-nowrap"
            >
              <span>Config</span>
              <ArrowRight className="w-3.5 h-3.5" />
            </button>
          </div>
        </aside>
      </div>
    </div>
  );
};
