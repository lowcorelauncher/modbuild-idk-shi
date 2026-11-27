import React from 'react';
import { ArrowLeft, ArrowRight, Cpu, Layers, Play, Plus, MemoryStick } from 'lucide-react';
import { LauncherInstance, MC_VERSION_OPTIONS } from '../data/launcherData';

interface InstancesViewProps {
  instances: LauncherInstance[];
  selectedInstance: LauncherInstance;
  launchingId: string | null;
  onBackHome: () => void;
  onSelectInstance: (id: string) => void;
  onChangeVersion: (id: string, newVersion: string) => void;
  onLaunch: (inst: LauncherInstance) => void;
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
  onLaunch,
  onConfigure,
  onOpenCreateModal,
}) => {
  const isLaunching = launchingId === selectedInstance.id;

  return (
    <div className="flex-1 overflow-y-auto px-10 py-6">
      {/* Top Breadcrumb & Header */}
      <div className="flex flex-wrap items-end justify-between gap-4 mb-6">
        <div>
          <button
            type="button"
            onClick={onBackHome}
            className="inline-flex items-center gap-1.5 text-xs font-medium text-[#94A3B8] hover:text-white transition-colors cursor-pointer mb-2"
          >
            <ArrowLeft className="w-3.5 h-3.5" />
            <span>Back to Home</span>
          </button>
          <h1 className="text-3xl font-extrabold tracking-tight text-white">Instances</h1>
          <p className="mt-1 text-sm text-[#94A3B8]">
            Isolated Minecraft profiles with dedicated mod folders, memory caps, and Safe Multiplayer defaults.
          </p>
        </div>

        <button
          type="button"
          onClick={onOpenCreateModal}
          className="inline-flex items-center gap-2 px-4 py-2.5 rounded-lg bg-[#121721] hover:bg-[#1A2332] border border-[#1F2937] hover:border-[var(--lc-accent)]/70 text-sm font-semibold text-white transition-colors cursor-pointer whitespace-nowrap shrink-0"
        >
          <Plus className="w-4 h-4 text-[var(--lc-accent)]" />
          <span>New Instance</span>
        </button>
      </div>

      {/* Master-Detail Split Layout */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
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

        {/* Right Pane: Sticky Inspector Panel */}
        <aside className="lg:col-span-4 lg:sticky lg:top-6 rounded-[14px] bg-[#121721]/90 border border-[#1F2937] p-5 flex flex-col gap-4">
          <div className="relative h-[164px] rounded-[10px] overflow-hidden border border-[#1F2937]">
            <img
              src={selectedInstance.artwork}
              alt={selectedInstance.name}
              referrerPolicy="no-referrer"
              className="w-full h-full object-cover"
            />
            <div
              className="absolute inset-0"
              style={{
                background: 'linear-gradient(180deg, transparent 40%, rgba(18,23,33,0.9) 100%)',
              }}
            />
          </div>

          <div>
            <h2 className="text-xl font-extrabold text-white tracking-tight">
              {selectedInstance.subtitle}
            </h2>
            {/* Clean unboxed gameplay/optimization tags */}
            <div className="mt-1.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs font-medium text-[var(--lc-accent)]">
              {selectedInstance.tags.map((tag, idx) => (
                <React.Fragment key={tag}>
                  {idx > 0 && <span className="text-[#475569]" aria-hidden="true">·</span>}
                  <span>{tag}</span>
                </React.Fragment>
              ))}
            </div>
            <p className="mt-3 text-[13px] leading-relaxed text-[#94A3B8]">
              {selectedInstance.description}
            </p>
          </div>

          {/* Quick-spec metrics */}
          <div className="grid grid-cols-3 gap-2 pt-3 border-t border-[#1F2937]">
            <div className="flex flex-col gap-0.5">
              <span className="text-[11px] text-[#64748B] flex items-center gap-1">
                <MemoryStick className="w-3 h-3" />
                RAM
              </span>
              <span className="text-xs font-mono font-semibold text-[#F8FAFC] tabular-nums">
                {selectedInstance.ramMb} MB
              </span>
            </div>
            <div className="flex flex-col gap-0.5">
              <span className="text-[11px] text-[#64748B] flex items-center gap-1">
                <Cpu className="w-3 h-3" />
                Runtime
              </span>
              <span className="text-xs font-mono font-semibold text-[#F8FAFC] tabular-nums">
                {selectedInstance.javaVersion}
              </span>
            </div>
            <div className="flex flex-col gap-0.5">
              <span className="text-[11px] text-[#64748B] flex items-center gap-1">
                <Layers className="w-3 h-3" />
                Mods
              </span>
              <span className="text-xs font-mono font-semibold text-[#F8FAFC] tabular-nums">
                {selectedInstance.mods.length} Active
              </span>
            </div>
          </div>

          {/* Version Dropdown */}
          <div className="flex items-center justify-between gap-3 pt-3 border-t border-[#1F2937]">
            <label htmlFor="inspector-version" className="text-xs font-medium text-[#94A3B8]">
              Minecraft Version
            </label>
            <select
              id="inspector-version"
              value={selectedInstance.version}
              onChange={(e) => onChangeVersion(selectedInstance.id, e.target.value)}
              className="px-3 py-1.5 rounded-lg bg-[#0D1117] border border-[#1F2937] hover:border-[#334155] focus:border-[var(--lc-accent)] text-xs font-mono text-white outline-none cursor-pointer"
            >
              {MC_VERSION_OPTIONS.map((v) => (
                <option key={v} value={v}>
                  {v}
                </option>
              ))}
            </select>
          </div>

          {/* Dual Action Buttons */}
          <div className="grid grid-cols-2 gap-2.5 pt-2">
            <button
              type="button"
              onClick={() => onLaunch(selectedInstance)}
              disabled={isLaunching}
              className="inline-flex items-center justify-center gap-2 py-2.5 px-4 rounded-lg text-sm font-bold text-[#04130D] cursor-pointer transition-opacity whitespace-nowrap disabled:opacity-70"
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
              onClick={() => onConfigure(selectedInstance)}
              className="inline-flex items-center justify-center gap-1.5 py-2.5 px-4 rounded-lg bg-[#161D29] hover:bg-[#1E293B] border border-[#1F2937] text-sm font-semibold text-white transition-colors cursor-pointer whitespace-nowrap"
            >
              <span>Configure</span>
              <ArrowRight className="w-3.5 h-3.5" />
            </button>
          </div>
        </aside>
      </div>
    </div>
  );
};
