import React, { useState } from 'react';
import {
  Check,
  Copy,
  Crown,
  ExternalLink,
  HeartHandshake,
  ShieldCheck,
  Sparkles,
} from 'lucide-react';
import { LOWCORE_STORE_PACKS, StorePackEntry } from '../data/launcherData';

const DISCORD_INVITE_URL = 'https://discord.gg/VK8eZZY8T7';
const PATREON_DONATE_URL =
  'https://www.patreon.com/LowCoreLauncher/posts/support-my-work-174078024?utm_medium=clipboard_copy&utm_source=copyLink&utm_campaign=postshare_creator&utm_content=join_link';

const PACK_ICONS: Record<StorePackEntry['icon'], React.ComponentType<{ className?: string }>> = {
  crown: Crown,
  sparkles: Sparkles,
  shield: ShieldCheck,
  heart: HeartHandshake,
};

export const StoreView: React.FC<{
  activeUsername: string;
  onNotify: (msg: string) => void;
}> = ({ activeUsername, onNotify }) => {
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [tagText, setTagText] = useState<string>('PRO');
  const [iconStyle, setIconStyle] = useState<string>('Auto (Gold PRO)');
  const [showStar, setShowStar] = useState<boolean>(true);
  const [showTag, setShowTag] = useState<boolean>(true);
  const [goldName, setGoldName] = useState<boolean>(true);

  const handleOrder = async (pack: StorePackEntry) => {
    try {
      await navigator.clipboard.writeText(pack.orderTemplate);
      setCopiedId(pack.id);
      window.setTimeout(() => setCopiedId((cur) => (cur === pack.id ? null : cur)), 2500);
      onNotify(`Copied order request for ${pack.title} — paste it in Discord #paid-donations.`);
    } catch {
      onNotify(`Opening Discord #paid-donations for ${pack.title}.`);
    }
    window.open(DISCORD_INVITE_URL, '_blank', 'noopener,noreferrer');
  };

  const cleanTag =
    tagText
      .replace(/[^A-Za-z0-9_+\-★ ]/g, '')
      .trim()
      .slice(0, 10) || 'PRO';

  const badgeTone =
    iconStyle === 'Crimson'
      ? '#FB7185'
      : iconStyle === 'Chroma [PRO]'
        ? '#C084FC'
        : iconStyle === 'Classic White'
          ? '#F8FAFC'
          : '#FBBF24';

  return (
    <div className="flex-1 overflow-y-auto px-10 py-6 space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <div className="text-[11px] font-mono uppercase tracking-[0.18em] text-[var(--lc-accent)]">
            LowCore Supporter Store
          </div>
          <h1 className="text-3xl font-extrabold tracking-tight text-white mt-1">
            Special Packs &amp; PRO Upgrades
          </h1>
          <p className="mt-1 text-sm text-[#94A3B8]">
            Delivered as single-use{' '}
            <code className="text-[#CBD5E1] font-mono">LCX-XXXXX-XXXXX-XXXXX</code>{' '}
            keys through Discord <span className="text-[#CBD5E1]">#paid-donations</span> or Patreon.
          </p>
        </div>

        <a
          href={PATREON_DONATE_URL}
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex items-center gap-2 px-4 py-2 rounded-lg text-xs font-bold text-[#04130D]"
          style={{
            background:
              'linear-gradient(95deg, var(--lc-accent, #10B981), var(--lc-accent-2, #06B6D4))',
          }}
        >
          <span>Open Patreon Support</span>
          <ExternalLink className="w-3.5 h-3.5" />
        </a>
      </div>

      {/* Store Catalog Grid */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {LOWCORE_STORE_PACKS.map((pack) => {
          const Icon = PACK_ICONS[pack.icon];
          const isCopied = copiedId === pack.id;
          return (
            <div
              key={pack.id}
              className="rounded-[12px] bg-[#121721] border border-[#1F2937] p-5 flex flex-col justify-between gap-4"
            >
              <div className="space-y-3">
                <div className="flex items-start justify-between gap-3">
                  <div className="flex items-center gap-3">
                    <div
                      className="w-10 h-10 rounded-lg border flex items-center justify-center shrink-0"
                      style={{
                        borderColor: `${pack.accent}55`,
                        backgroundColor: `${pack.accent}1A`,
                        color: pack.accent,
                      }}
                    >
                      <Icon className="w-4 h-4" />
                    </div>
                    <div>
                      <div
                        className="text-[11px] font-mono uppercase tracking-wider font-semibold"
                        style={{ color: pack.accent }}
                      >
                        {pack.eyebrow}
                      </div>
                      <h2 className="text-base font-bold text-white">{pack.title}</h2>
                    </div>
                  </div>
                  <span className="text-[11px] font-mono text-[#94A3B8] shrink-0">
                    {pack.delivery}
                  </span>
                </div>

                <p className="text-xs text-[#94A3B8] leading-relaxed">{pack.description}</p>

                <ul className="space-y-1.5 text-xs text-[#CBD5E1] border-t border-[#1F2937] pt-3">
                  {pack.highlights.map((item) => (
                    <li key={item} className="flex items-center gap-2">
                      <Check className="w-3.5 h-3.5 shrink-0" style={{ color: pack.accent }} />
                      <span>{item}</span>
                    </li>
                  ))}
                </ul>
              </div>

              <div className="flex flex-wrap items-center gap-2.5 pt-2">
                <button
                  type="button"
                  onClick={() => handleOrder(pack)}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg text-xs font-bold text-[#04130D] cursor-pointer"
                  style={{
                    background:
                      'linear-gradient(95deg, var(--lc-accent, #10B981), var(--lc-accent-2, #06B6D4))',
                  }}
                >
                  {isCopied ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
                  <span>{isCopied ? 'Copied & Opening Discord' : 'Copy Request & Discord'}</span>
                </button>
                <a
                  href={PATREON_DONATE_URL}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-[#0D1117] hover:bg-[#161E2B] border border-[#1F2937] text-xs font-semibold text-[#CBD5E1] transition-colors"
                >
                  <span>Patreon</span>
                  <ExternalLink className="w-3 h-3" />
                </a>
              </div>
            </div>
          );
        })}
      </div>

      {/* Free Core Feature Highlight: Zero-Lag Replay Mod */}
      <div className="rounded-[12px] bg-[#121721] border border-[#10B981]/35 p-5 flex flex-wrap items-center justify-between gap-4">
        <div className="space-y-1 max-w-2xl">
          <div className="text-[11px] font-mono uppercase tracking-wider font-semibold text-[#10B981]">
            100% FREE FOR EVERYONE  •  ZERO-LAG GUARANTEE
          </div>
          <h2 className="text-base font-bold text-white">
            Zero-Lag Replay Mod &amp; Launcher Telemetry Vault
          </h2>
          <p className="text-xs text-[#94A3B8] leading-relaxed">
            Pre-allocated ring-buffer capture records full PvP movements, hits, totem pops &amp; combat bookmarks into compressed{' '}
            <code className="text-[#CBD5E1] font-mono">.lcr</code> clips on a background I/O thread so FPS stays untouched.
          </p>
        </div>
        <div className="text-right font-mono text-xs text-[#10B981]">
          Included Free · Replays Tab
        </div>
      </div>

      {/* Live Interactive Sovereign In-Game Badge Previewer */}
      <div className="rounded-[12px] bg-[#121721] border border-[#1F2937] p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-sm font-bold text-white">
              Sovereign In-Game Badge &amp; Custom [★ TAG] Preview
            </h2>
            <p className="text-xs text-[#94A3B8] mt-0.5">
              Configured inside the desktop launcher Premium tab and synced straight into Minecraft nametags &amp; Tab lists.
            </p>
          </div>
          <span className="text-[11px] font-mono text-[#F59E0B]">Included in PRO Pass</span>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
          <div>
            <label className="block text-[11px] font-medium text-[#94A3B8] mb-1">Icon Style</label>
            <select
              value={iconStyle}
              onChange={(e) => setIconStyle(e.target.value)}
              className="w-full px-3 py-2 rounded-lg bg-[#0D1117] border border-[#1F2937] text-xs text-white outline-none"
            >
              <option>Auto (Gold PRO)</option>
              <option>Classic White</option>
              <option>Crimson</option>
              <option>Chroma [PRO]</option>
              <option>Text Tag</option>
            </select>
          </div>
          <div>
            <label className="block text-[11px] font-medium text-[#94A3B8] mb-1">
              Custom [TAG] (max 10)
            </label>
            <input
              type="text"
              maxLength={10}
              value={tagText}
              onChange={(e) => setTagText(e.target.value)}
              className="w-full px-3 py-2 rounded-lg bg-[#0D1117] border border-[#1F2937] text-xs text-white font-mono outline-none"
            />
          </div>
          <div className="flex items-end gap-4 pb-1.5 text-xs text-[#CBD5E1]">
            <label className="inline-flex items-center gap-1.5 cursor-pointer">
              <input
                type="checkbox"
                checked={showStar}
                onChange={(e) => setShowStar(e.target.checked)}
                className="accent-[#10B981]"
              />
              <span>Star (★)</span>
            </label>
            <label className="inline-flex items-center gap-1.5 cursor-pointer">
              <input
                type="checkbox"
                checked={showTag}
                onChange={(e) => setShowTag(e.target.checked)}
                className="accent-[#10B981]"
              />
              <span>[TAG]</span>
            </label>
            <label className="inline-flex items-center gap-1.5 cursor-pointer">
              <input
                type="checkbox"
                checked={goldName}
                onChange={(e) => setGoldName(e.target.checked)}
                className="accent-[#10B981]"
              />
              <span>Gold Name</span>
            </label>
          </div>
        </div>

        <div className="rounded-lg bg-[#0D1117] border border-[#1F2937] px-4 py-3 text-sm font-bold flex items-center gap-2">
          <span className="text-xs font-medium text-[#64748B]">In-Game Nametag:</span>
          <span style={{ color: badgeTone }}>
            {showStar ? '★ ' : ''}
            {showTag || iconStyle === 'Text Tag' ? `[${cleanTag}] ` : ''}
          </span>
          <span style={{ color: goldName ? '#FBBF24' : '#F8FAFC' }}>{activeUsername}</span>
        </div>
      </div>
    </div>
  );
};
