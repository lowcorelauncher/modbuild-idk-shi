import React from 'react';
import { LayoutGrid, Play, SlidersHorizontal, ShieldCheck, Zap } from 'lucide-react';
import { LauncherInstance } from '../data/launcherData';

interface HomeViewProps {
  instances: LauncherInstance[];
  selectedInstance: LauncherInstance;
  launchingId: string | null;
  onSelectInstance: (id: string) => void;
  onLaunch: (inst: LauncherInstance) => void;
  onOptimize: (inst: LauncherInstance) => void;
  onConfigure: (inst: LauncherInstance) => void;
  onOpenAllInstances: () => void;
}

export const HomeView: React.FC<HomeViewProps> = ({
  instances,
  selectedInstance,
  launchingId,
  onSelectInstance,
  onLaunch,
  onOptimize,
  onConfigure,
  onOpenAllInstances,
}) => {
  const isLaunching = launchingId === selectedInstance.id;

  return (
    <div className="relative flex-1 min-h-[640px] flex flex-col justify-between overflow-hidden">
      {/* Full-bleed darkened artwork backdrop fading cleanly into obsidian base */}
      <div className="absolute inset-0 pointer-events-none select-none">
        <img
          src={selectedInstance.artwork}
          alt={`${selectedInstance.name} backdrop`}
          referrerPolicy="no-referrer"
          className="w-full h-full object-cover object-center transition-opacity duration-300"
        />
        <div
          className="absolute inset-0"
          style={{
            background:
              'linear-gradient(90deg, rgba(9,12,16,0.92) 0%, rgba(9,12,16,0.62) 48%, rgba(9,12,16,0.22) 100%)',
          }}
        />
        <div
          className="absolute inset-0"
          style={{
            background:
              'linear-gradient(180deg, rgba(9,12,16,0.38) 0%, rgba(9,12,16,0.12) 38%, rgba(9,12,16,0.92) 82%, var(--lc-bg, #090C10) 100%)',
          }}
        />
      </div>

      {/* Left-aligned Hero Focal Area */}
      <div className="relative z-10 flex-1 flex flex-col justify-center px-10 pt-10 pb-6 max-w-2xl">
        {/* Floating glass status pill above title */}
        <div className="inline-flex items-center gap-2 self-start px-3.5 py-1.5 rounded-full bg-[#121721]/80 backdrop-blur-md border border-[#1F2937] text-xs font-semibold text-[#CBD5E1] mb-4">
          <ShieldCheck className="w-3.5 h-3.5 text-[var(--lc-accent)] shrink-0" />
          <span className="whitespace-nowrap">
            LowCore Engine · {selectedInstance.loader} {selectedInstance.version}
          </span>
        </div>

        <h1 className="text-5xl sm:text-6xl font-extrabold tracking-tight text-[#F8FAFC] leading-[1.04] text-balance">
          {selectedInstance.name}
        </h1>

        <p className="mt-3 text-sm text-[#CBD5E1] font-medium flex flex-wrap items-center gap-x-2.5 gap-y-1">
          <span>{selectedInstance.subtitle}</span>
          <span className="text-[#475569]" aria-hidden="true">·</span>
          <span className="font-mono tabular-nums text-[#94A3B8]">
            {(selectedInstance.ramMb / 1024).toFixed(1)} GB RAM
          </span>
          <span className="text-[#475569]" aria-hidden="true">·</span>
          <span className="font-mono tabular-nums text-[#94A3B8]">
            {selectedInstance.mods.filter((m) => m.enabled).length} Mods
          </span>
          <span className="text-[#475569]" aria-hidden="true">·</span>
          <span className="text-[var(--lc-accent)]">
            {selectedInstance.lowEndBoost ? 'Low-End Boost Active' : 'Balanced Mode'}
          </span>
        </p>

        {/* Primary Launch CTA + Quick Optimize & Settings icon buttons */}
        <div className="mt-6 flex items-center gap-3">
          <button
            type="button"
            onClick={() => onLaunch(selectedInstance)}
            disabled={isLaunching}
            className="inline-flex items-center justify-center gap-2.5 px-7 py-3 rounded-lg text-sm font-bold text-[#04130D] cursor-pointer transition-all duration-150 whitespace-nowrap shrink-0 disabled:opacity-70 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#10B981]"
            style={{
              background:
                'linear-gradient(95deg, var(--lc-accent, #10B981) 0%, var(--lc-accent-2, #06B6D4) 100%)',
              boxShadow: '0 8px 28px -6px rgba(16, 185, 129, 0.45)',
            }}
          >
            <Play className="w-4 h-4 fill-current" />
            <span>{isLaunching ? 'Launching...' : 'Launch'}</span>
          </button>

          <button
            type="button"
            onClick={() => onOptimize(selectedInstance)}
            title="1-Click Optimize FPS"
            aria-label="1-Click Optimize FPS"
            className="h-[44px] px-4 inline-flex items-center justify-center gap-2 rounded-lg bg-[#121721]/85 hover:bg-[#1B2433] border border-[#1F2937] hover:border-[var(--lc-accent)]/70 text-xs font-bold text-white transition-colors cursor-pointer shrink-0"
          >
            <Zap className="w-4 h-4 text-[var(--lc-accent)]" />
            <span>Optimize</span>
          </button>

          <button
            type="button"
            onClick={() => onConfigure(selectedInstance)}
            title="Configure instance"
            aria-label="Configure instance"
            className="h-[44px] w-[44px] inline-flex items-center justify-center rounded-lg bg-[#121721]/85 hover:bg-[#1B2433] border border-[#1F2937] hover:border-[var(--lc-accent)]/60 text-[#CBD5E1] hover:text-white transition-colors cursor-pointer shrink-0"
          >
            <SlidersHorizontal className="w-4 h-4" />
          </button>
        </div>
      </div>

      {/* Bottom Horizontal Switcher Dock */}
      <div className="relative z-10 px-10 pb-8">
        <div className="flex items-stretch gap-4">
          <div className="flex-1 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
            {instances.slice(0, 3).map((inst) => {
              const active = inst.id === selectedInstance.id;
              return (
                <button
                  key={inst.id}
                  type="button"
                  onClick={() => onSelectInstance(inst.id)}
                  className={`group relative h-[134px] rounded-[12px] overflow-hidden text-left transition-all duration-150 cursor-pointer focus-visible:outline-2 focus-visible:outline-[#10B981] ${
                    active
                      ? 'border-2 border-[var(--lc-accent)]'
                      : 'border border-[#1F2937] hover:border-[#334155]'
                  }`}
                  style={
                    active
                      ? { boxShadow: '0 0 0 1px rgba(16,185,129,0.28), 0 12px 26px -10px rgba(16,185,129,0.45)' }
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
                        'linear-gradient(180deg, rgba(9,12,16,0.12) 0%, rgba(9,12,16,0.88) 100%)',
                    }}
                  />
                  <div className="absolute inset-x-0 bottom-0 p-4 flex items-end justify-between gap-2">
                    <div className="min-w-0">
                      <div className="text-lg font-extrabold text-white tracking-tight truncate">
                        {inst.name}
                      </div>
                      <div className="text-xs text-[#94A3B8] truncate">
                        {inst.subtitle}
                      </div>
                    </div>
                    <span
                      className={`text-[11px] font-mono font-semibold whitespace-nowrap shrink-0 ${
                        active ? 'text-[var(--lc-accent)]' : 'text-[#94A3B8]'
                      }`}
                    >
                      {inst.loader}
                    </span>
                  </div>
                </button>
              );
            })}
          </div>

          {/* All Instances Grid Button on far right */}
          <button
            type="button"
            onClick={onOpenAllInstances}
            className="w-[104px] shrink-0 rounded-[12px] bg-[#121721]/85 hover:bg-[#192231] border border-[#1F2937] hover:border-[var(--lc-accent)]/60 flex flex-col items-center justify-center gap-2 text-[#94A3B8] hover:text-white transition-colors cursor-pointer"
          >
            <LayoutGrid className="w-6 h-6" />
            <span className="text-[11px] font-semibold whitespace-nowrap">All Instances</span>
          </button>
        </div>
      </div>
    </div>
  );
};
