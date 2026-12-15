import React, { useMemo, useState } from 'react';
import {
  ArrowLeft,
  Check,
  ChevronLeft,
  ChevronRight,
  Download,
  LayoutGrid,
  List,
  Plus,
  Search,
  ShieldAlert,
} from 'lucide-react';
import {
  LauncherInstance,
  MOD_HUB_CATALOG,
  MOD_HUB_CATEGORIES,
  ModHubEntry,
} from '../data/launcherData';

interface ModHubViewProps {
  instances: LauncherInstance[];
  targetInstanceId: string;
  onSelectTargetInstance: (id: string) => void;
  onBack: () => void;
  onRequestInstallMod: (instId: string, mod: ModHubEntry) => void;
  onRemoveMod: (instId: string, modId: string) => void;
}

export const ModHubView: React.FC<ModHubViewProps> = ({
  instances,
  targetInstanceId,
  onSelectTargetInstance,
  onBack,
  onRequestInstallMod,
  onRemoveMod,
}) => {
  const [source, setSource] = useState<'Modrinth' | 'CurseForge'>('Modrinth');
  const [viewMode, setViewMode] = useState<'grid' | 'list'>('grid');
  const [category, setCategory] = useState('All');
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(1);

  const targetInstance =
    instances.find((i) => i.id === targetInstanceId) ?? instances[0];

  const installedIds = useMemo(() => {
    const map = new Map<string, { bundled?: boolean }>();
    targetInstance.mods.forEach((m) => map.set(m.id, { bundled: m.bundled }));
    return map;
  }, [targetInstance]);

  const filteredMods = useMemo(() => {
    const q = query.trim().toLowerCase();
    return MOD_HUB_CATALOG.filter((m) => {
      if (!m.sources.includes(source)) return false;
      if (category !== 'All' && m.category !== category) return false;
      if (
        q &&
        !m.title.toLowerCase().includes(q) &&
        !m.author.toLowerCase().includes(q) &&
        !m.description.toLowerCase().includes(q)
      ) {
        return false;
      }
      return true;
    });
  }, [source, category, query]);

  const pageSize = 6;
  const totalPages = Math.max(1, Math.ceil(filteredMods.length / pageSize));
  const safePage = Math.min(page, totalPages);
  const visibleMods = filteredMods.slice((safePage - 1) * pageSize, safePage * pageSize);

  return (
    <div className="flex-1 overflow-y-auto px-10 py-6">
      <button
        type="button"
        onClick={onBack}
        className="inline-flex items-center gap-1.5 text-xs font-medium text-[#94A3B8] hover:text-white transition-colors cursor-pointer mb-2"
      >
        <ArrowLeft className="w-3.5 h-3.5" />
        <span>Back to Instances</span>
      </button>

      {/* Header & Controls */}
      <div className="flex flex-wrap items-end justify-between gap-4 mb-6">
        <div>
          <h1 className="text-3xl font-extrabold tracking-tight text-white">Mod Hub</h1>
          <div className="mt-2 flex items-center gap-2 text-xs text-[#94A3B8]">
            <span>for</span>
            <select
              aria-label="Target instance"
              value={targetInstance.id}
              onChange={(e) => onSelectTargetInstance(e.target.value)}
              className="px-3 py-1.5 rounded-lg bg-[#121721] border border-[#1F2937] hover:border-[#334155] focus:border-[var(--lc-accent)] text-xs font-semibold text-white outline-none cursor-pointer"
            >
              {instances.map((inst) => (
                <option key={inst.id} value={inst.id}>
                  {inst.version} {inst.loader} · {inst.subtitle}
                </option>
              ))}
            </select>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          {/* Grid / List View Toggle */}
          <div className="inline-flex items-center p-1 rounded-lg bg-[#121721] border border-[#1F2937]">
            <button
              type="button"
              onClick={() => setViewMode('grid')}
              aria-label="Grid view"
              className={`p-1.5 rounded-md transition-colors cursor-pointer ${
                viewMode === 'grid'
                  ? 'bg-[#1E293B] text-white'
                  : 'text-[#64748B] hover:text-white'
              }`}
            >
              <LayoutGrid className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => setViewMode('list')}
              aria-label="List view"
              className={`p-1.5 rounded-md transition-colors cursor-pointer ${
                viewMode === 'list'
                  ? 'bg-[#1E293B] text-white'
                  : 'text-[#64748B] hover:text-white'
              }`}
            >
              <List className="w-4 h-4" />
            </button>
          </div>

          {/* Segmented Source Switcher: Modrinth / CurseForge */}
          <div className="inline-flex items-center p-1 rounded-lg bg-[#121721] border border-[#1F2937]">
            {(['Modrinth', 'CurseForge'] as const).map((src) => (
              <button
                key={src}
                type="button"
                onClick={() => {
                  setSource(src);
                  setPage(1);
                }}
                className={`px-3 py-1.5 rounded-md text-xs font-semibold transition-colors cursor-pointer whitespace-nowrap ${
                  source === src
                    ? 'bg-[#10B981]/20 text-[#34D399]'
                    : 'text-[#94A3B8] hover:text-white'
                }`}
              >
                {src}
              </button>
            ))}
          </div>

          {/* Search Input */}
          <div className="relative">
            <Search className="w-4 h-4 text-[#64748B] absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="text"
              value={query}
              onChange={(e) => {
                setQuery(e.target.value);
                setPage(1);
              }}
              placeholder="Search mods..."
              className="pl-9 pr-3.5 py-2 rounded-lg bg-[#0D1117] border border-[#1F2937] focus:border-[var(--lc-accent)] text-xs text-white placeholder-[#64748B] outline-none w-56"
            />
          </div>
        </div>
      </div>

      {/* Main Split: Category Sidebar + 3-Col Grid */}
      <div className="flex flex-col md:flex-row gap-6 items-start">
        {/* Scrollable Category Sidebar */}
        <aside className="w-full md:w-48 shrink-0 md:sticky md:top-6">
          <div className="text-[11px] font-semibold text-[#64748B] px-3 mb-2">
            Categories
          </div>
          <nav className="flex md:flex-col gap-1 overflow-x-auto md:max-h-[470px] md:overflow-y-auto pr-1">
            {MOD_HUB_CATEGORIES.map((cat) => {
              const active = category === cat;
              return (
                <button
                  key={cat}
                  type="button"
                  onClick={() => {
                    setCategory(cat);
                    setPage(1);
                  }}
                  className={`text-left px-3 py-2 rounded-lg text-xs font-medium whitespace-nowrap transition-colors cursor-pointer ${
                    active
                      ? 'bg-[#121721] text-[var(--lc-accent)] font-semibold border border-[#1F2937]'
                      : 'text-[#94A3B8] hover:text-white hover:bg-[#121721]/50 border border-transparent'
                  }`}
                >
                  {cat}
                </button>
              );
            })}
          </nav>
        </aside>

        {/* Mod Cards */}
        <div className="flex-1 min-w-0 space-y-5">
          {visibleMods.length === 0 ? (
            <div className="rounded-[12px] bg-[#121721] border border-[#1F2937] p-12 text-center">
              <p className="text-sm font-semibold text-white">No mods matched your filter</p>
              <p className="text-xs text-[#94A3B8] mt-1">
                Try clearing your search query or switching categories.
              </p>
            </div>
          ) : viewMode === 'grid' ? (
            <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-3 gap-4">
              {visibleMods.map((mod) => {
                const instState = installedIds.get(mod.id);
                const isInstalled = Boolean(instState);
                const isBundled = Boolean(instState?.bundled);

                return (
                  <article
                    key={mod.id}
                    className="rounded-[12px] bg-[#121721] border border-[#1F2937] hover:border-[#334155] overflow-hidden flex flex-col transition-colors"
                  >
                    {/* Soft blurred tinted icon header backdrop + crisp centered icon */}
                    <div className="relative h-[106px] flex items-center justify-center overflow-hidden bg-[#0B1018]">
                      <div
                        className="absolute inset-0 opacity-35 blur-2xl scale-125 pointer-events-none"
                        style={{
                          background: `radial-gradient(circle at center, ${mod.accentTo}, ${mod.accentFrom} 60%, transparent 90%)`,
                        }}
                      />
                      <div
                        className="relative z-10 w-14 h-14 rounded-xl flex items-center justify-center text-lg font-extrabold font-mono text-white border border-white/15 shadow-lg"
                        style={{
                          background: `linear-gradient(135deg, ${mod.accentFrom}, ${mod.accentTo})`,
                        }}
                      >
                        {mod.iconGlyph}
                      </div>
                    </div>

                    <div className="p-4 flex-1 flex flex-col">
                      <div className="flex items-start justify-between gap-2">
                        <h3 className="text-sm font-bold text-white truncate">{mod.title}</h3>
                        {mod.serverRiskReason && (
                          <span
                            title="Server ban risk warning applies"
                            className="text-amber-400 shrink-0"
                          >
                            <ShieldAlert className="w-3.5 h-3.5" />
                          </span>
                        )}
                      </div>
                      <div className="text-xs text-[#64748B] mt-0.5">
                        by {mod.author} · {mod.category}
                      </div>
                      <p className="mt-2.5 text-xs text-[#94A3B8] leading-relaxed line-clamp-2 flex-1">
                        {mod.description}
                      </p>

                      <div className="mt-4 pt-3 border-t border-[#1F2937]/80 flex items-center justify-between gap-2">
                        <span className="inline-flex items-center gap-1.5 text-xs font-mono tabular-nums text-[#94A3B8]">
                          <Download className="w-3.5 h-3.5 text-[#64748B]" />
                          {mod.downloads}
                        </span>

                        {isBundled ? (
                          <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-md bg-[#10B981]/15 border border-[#10B981]/35 text-[11px] font-semibold text-[#34D399]">
                            <Check className="w-3 h-3" />
                            Bundled
                          </span>
                        ) : isInstalled ? (
                          <button
                            type="button"
                            onClick={() => onRemoveMod(targetInstance.id, mod.id)}
                            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-md bg-[#06B6D4]/15 hover:bg-rose-500/15 border border-[#06B6D4]/35 hover:border-rose-500/40 text-[11px] font-semibold text-[#22D3EE] hover:text-rose-300 transition-colors cursor-pointer"
                          >
                            <Check className="w-3 h-3" />
                            Installed
                          </button>
                        ) : (
                          <button
                            type="button"
                            onClick={() => onRequestInstallMod(targetInstance.id, mod)}
                            className="inline-flex items-center gap-1 px-3 py-1 rounded-md bg-[#161D29] hover:bg-[var(--lc-accent)] border border-[#1F2937] hover:border-transparent text-[11px] font-bold text-white hover:text-[#04130D] transition-colors cursor-pointer"
                          >
                            <Plus className="w-3 h-3" />
                            Install
                          </button>
                        )}
                      </div>
                    </div>
                  </article>
                );
              })}
            </div>
          ) : (
            <div className="rounded-[12px] bg-[#121721] border border-[#1F2937] divide-y divide-[#1F2937]">
              {visibleMods.map((mod) => {
                const instState = installedIds.get(mod.id);
                const isInstalled = Boolean(instState);
                const isBundled = Boolean(instState?.bundled);
                return (
                  <div key={mod.id} className="p-4 flex items-center justify-between gap-4">
                    <div className="flex items-center gap-3.5 min-w-0">
                      <div
                        className="w-11 h-11 rounded-lg flex items-center justify-center text-sm font-extrabold font-mono text-white shrink-0"
                        style={{
                          background: `linear-gradient(135deg, ${mod.accentFrom}, ${mod.accentTo})`,
                        }}
                      >
                        {mod.iconGlyph}
                      </div>
                      <div className="min-w-0">
                        <div className="flex items-center gap-2">
                          <span className="text-sm font-bold text-white truncate">{mod.title}</span>
                          <span className="text-xs text-[#64748B]">by {mod.author}</span>
                          {mod.serverRiskReason && (
                            <ShieldAlert className="w-3.5 h-3.5 text-amber-400 shrink-0" />
                          )}
                        </div>
                        <p className="text-xs text-[#94A3B8] truncate mt-0.5">{mod.description}</p>
                      </div>
                    </div>

                    <div className="flex items-center gap-4 shrink-0">
                      <span className="text-xs font-mono tabular-nums text-[#94A3B8]">
                        {mod.downloads}
                      </span>
                      {isBundled ? (
                        <span className="px-2.5 py-1 rounded-md bg-[#10B981]/15 border border-[#10B981]/35 text-[11px] font-semibold text-[#34D399]">
                          Bundled
                        </span>
                      ) : isInstalled ? (
                        <button
                          type="button"
                          onClick={() => onRemoveMod(targetInstance.id, mod.id)}
                          className="px-2.5 py-1 rounded-md bg-[#06B6D4]/15 border border-[#06B6D4]/35 text-[11px] font-semibold text-[#22D3EE] cursor-pointer"
                        >
                          Installed
                        </button>
                      ) : (
                        <button
                          type="button"
                          onClick={() => onRequestInstallMod(targetInstance.id, mod)}
                          className="px-3 py-1 rounded-md bg-[#161D29] hover:bg-[var(--lc-accent)] text-[11px] font-bold text-white hover:text-[#04130D] border border-[#1F2937] cursor-pointer transition-colors"
                        >
                          + Install
                        </button>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}

          {/* Chunked Pagination Bar */}
          {totalPages > 1 && (
            <div className="flex flex-wrap items-center justify-between gap-3 pt-2">
              <span className="text-xs text-[#64748B] font-mono tabular-nums">
                Page {safePage} of {totalPages} · {filteredMods.length} results ({source})
              </span>
              <div className="flex flex-wrap items-center gap-1.5">
                <button
                  type="button"
                  disabled={safePage <= 1}
                  onClick={() => setPage((p) => Math.max(1, p - 1))}
                  className="h-8 px-2.5 rounded-lg text-xs font-semibold flex items-center gap-1 bg-[#121721] border border-[#1F2937] text-[#94A3B8] hover:text-white disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer transition-colors"
                >
                  <ChevronLeft className="w-3.5 h-3.5" />
                  Prev
                </button>
                {(() => {
                  const items: Array<number | 'dots-l' | 'dots-r'> = [];
                  if (totalPages <= 7) {
                    for (let i = 1; i <= totalPages; i++) items.push(i);
                  } else {
                    items.push(1);
                    const winStart = Math.max(2, safePage - 1);
                    const winEnd = Math.min(totalPages - 1, safePage + 1);
                    if (winStart > 2) items.push('dots-l');
                    for (let i = winStart; i <= winEnd; i++) items.push(i);
                    if (winEnd < totalPages - 1) items.push('dots-r');
                    items.push(totalPages);
                  }
                  return items.map((item) =>
                    typeof item === 'string' ? (
                      <span key={item} className="px-1 text-xs text-[#64748B] select-none">
                        …
                      </span>
                    ) : (
                      <button
                        key={item}
                        type="button"
                        onClick={() => setPage(item)}
                        className={`min-w-8 h-8 px-2.5 rounded-lg text-xs font-mono font-semibold transition-colors cursor-pointer whitespace-nowrap ${
                          item === safePage
                            ? 'bg-[var(--lc-accent)] text-[#04130D]'
                            : 'bg-[#121721] border border-[#1F2937] text-[#94A3B8] hover:text-white'
                        }`}
                      >
                        {item}
                      </button>
                    )
                  );
                })()}
                <button
                  type="button"
                  disabled={safePage >= totalPages}
                  onClick={() => setPage((p) => Math.min(totalPages, p + 1))}
                  className="h-8 px-2.5 rounded-lg text-xs font-semibold flex items-center gap-1 bg-[#121721] border border-[#1F2937] text-[#94A3B8] hover:text-white disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer transition-colors"
                >
                  Next
                  <ChevronRight className="w-3.5 h-3.5" />
                </button>
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    const input = e.currentTarget.elements.namedItem('pageJump') as HTMLInputElement | null;
                    const parsed = Number.parseInt(input?.value || '', 10);
                    if (!Number.isNaN(parsed)) {
                      const target = Math.max(1, Math.min(totalPages, parsed));
                      setPage(target);
                      if (input) input.value = String(target);
                    }
                  }}
                  className="flex items-center gap-1.5 ml-2 pl-2 border-l border-[#1F2937]"
                >
                  <span className="text-[11px] text-[#64748B]">Go to</span>
                  <input
                    name="pageJump"
                    type="number"
                    min={1}
                    max={totalPages}
                    placeholder={String(safePage)}
                    aria-label="Go to page"
                    className="w-14 h-8 px-2 rounded-lg text-xs font-mono text-center bg-[#0D1117] border border-[#1F2937] text-white focus:outline-none focus:border-[var(--lc-accent)]"
                  />
                  <button
                    type="submit"
                    className="h-8 px-2.5 rounded-lg text-xs font-semibold bg-[#121721] border border-[#1F2937] text-[#94A3B8] hover:text-white cursor-pointer transition-colors"
                  >
                    Go
                  </button>
                </form>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
