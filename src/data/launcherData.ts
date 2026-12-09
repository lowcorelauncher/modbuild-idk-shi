import hero1214 from '../assets/images/lowcore_hero_1214_1795792618642.jpg';
import worldTrial from '../assets/images/lowcore_world_trial_1795792616357.jpg';
import worldCherry from '../assets/images/lowcore_world_cherry_1795792620066.jpg';
import worldWarped from '../assets/images/lowcore_world_warped_1795792620713.jpg';
import playerAvatar from '../assets/images/lowcore_player_avatar_1795792621241.jpg';

export type ModLoader = 'Fabric' | 'NeoForge' | 'Forge' | 'Quilt' | 'Vanilla';

export interface InstalledItem {
  id: string;
  name: string;
  version: string;
  author: string;
  fileName: string;
  enabled: boolean;
  bundled?: boolean;
  serverRisk?: string;
}

export interface InstanceAnalytics {
  totalMinutes: number;
  sessions: number;
  activeDays: number;
  serversJoined: number;
  byDay: { label: string; minutes: number }[];
  byHour: { label: string; minutes: number }[];
  trend2W: { label: string; minutes: number }[];
  trend1M: { label: string; minutes: number }[];
  trend3M: { label: string; minutes: number }[];
}

export interface LauncherInstance {
  id: string;
  name: string;
  subtitle: string;
  version: string;
  loader: ModLoader;
  javaVersion: string;
  ramMb: number;
  artwork: string;
  customArtwork?: string;
  tags: string[];
  description: string;
  safeMultiplayer: boolean;
  lowEndBoost: boolean;
  mods: InstalledItem[];
  shaders: InstalledItem[];
  resourcePacks: InstalledItem[];
  logs: string[];
  analytics: InstanceAnalytics;
}

export interface AccountProfile {
  id: string;
  username: string;
  type: 'Microsoft' | 'Cracked';
  avatar: string;
}

export interface StorePackEntry {
  id: string;
  eyebrow: string;
  title: string;
  delivery: string;
  description: string;
  accent: string;
  icon: 'crown' | 'sparkles' | 'shield' | 'heart';
  highlights: string[];
  orderTemplate: string;
}

export const LOWCORE_STORE_PACKS: StorePackEntry[] = [
  {
    id: 'pro_lifetime',
    eyebrow: 'FLAGSHIP PASS',
    title: 'LowCore PRO Lifetime Pass',
    delivery: '1-Use LCX Key',
    description:
      'Permanent full-client unlock for 1 PC covering In-Game Cosmetics Studio, 3D interactive villages, animated .GIF capes, PRO glass themes, Horizon, and Auto-Tune.',
    accent: '#F59E0B',
    icon: 'crown',
    highlights: [
      'In-Game Cosmetics Studio: Elytra Sync, Halo/Crown/Wings & Pop FX',
      '6 Interactive 3D Villages + standing player on Home',
      'All 6 PRO Glass Themes + live Chroma RGB accents',
      '1-Click Quick-Play Auto-Join + Hardware Auto-Tune',
    ],
    orderTemplate:
      '[LowCore Store] Request: LowCore PRO Lifetime Pass (1x LCX Access Key) — #paid-donations.',
  },
  {
    id: 'cloak_drop',
    eyebrow: 'COSMETICS STUDIO',
    title: 'In-Game Cosmetics Studio + .GIF Capes',
    delivery: 'Included w/ PRO',
    description:
      'Unlock Animated Elytra Cape Sync, 3D Halo/Crown/Wings/Shoulder Companion, Kill & Totem Pop FX, Custom Hit Tint, Chroma Enchant Glint, and custom .GIF capes (Zero-Lag Replay & static .PNG capes stay Free!).',
    accent: '#EC4899',
    icon: 'sparkles',
    highlights: [
      'Animated Elytra Cape Sync + live 3D Wardrobe accessory preview',
      'Halo, Royal Crown, Dragon/Angel Wings & Shoulder Companion + RGB tint',
      'Kill & Totem Pop FX, Custom Hurt Flash Tint & Chroma Enchant Glint',
    ],
    orderTemplate:
      '[LowCore Store] Request: LowCore PRO Key for In-Game Cosmetics Studio & Animated .GIF Capes — #paid-donations.',
  },
  {
    id: 'sovereign_badge',
    eyebrow: 'MULTIPLAYER FLAIR',
    title: 'Sovereign In-Game Badge & [★ TAG]',
    delivery: 'Included w/ PRO',
    description:
      'Customize your nametag prefix, [TAG] badge text, Crown Star, and Golden Nameplate directly inside the launcher and sync straight in-game.',
    accent: '#10B981',
    icon: 'shield',
    highlights: [
      'Custom up-to-10-character [TAG] broadcast to LowCore peers',
      'Auto Gold PRO, Crimson, or Chroma Halo badge styling',
      'Visible on world nametags, Tab list, and client menus',
    ],
    orderTemplate:
      '[LowCore Store] Request: LowCore PRO Key for Sovereign In-Game Badge & Custom [TAG] — #paid-donations.',
  },
  {
    id: 'duo_bundle',
    eyebrow: 'SQUAD BUNDLE',
    title: 'PRO Duo Gift Bundle (2× Keys)',
    delivery: '2× LCX Keys',
    description:
      'Order two single-use LCX keys together via Discord #paid-donations so both you and a teammate get full PRO access on Windows or Linux.',
    accent: '#06B6D4',
    icon: 'heart',
    highlights: [
      '2 independent LCX keys valid on Windows & Linux',
      'Full Wardrobe skin & PRO In-Game Cosmetics Studio for both players',
      'Ideal for Cracked or Microsoft co-op squads',
    ],
    orderTemplate:
      '[LowCore Store] Request: PRO Duo Gift Bundle (2x LCX Access Keys for me + friend) — #paid-donations.',
  },
];

export const LOWCORE_CHANGELOG: string[] = [
  'v1.3.5 Performance, Startup & In-Game Replay Vault: Sped up cold launcher boot by deferring secondary startup tasks, eliminated progressive idle tab lag on Home 3D Village & Wardrobe 3D stage with adaptive throttling and LRU caches, capped console buffer size, and dedicated Replay Vault strictly to in-game Minecraft capture.',
  'Zero-Lag Replay Mod [FREE] & PRO In-Game Cosmetics Studio: Added lock-free binary .lcr replay capture + launcher Replay Vault free for every user, plus PRO-only Elytra Cape Sync, 3D Halo/Crown/Wings, Kill & Totem Pop FX, Hit Tint & Chroma Glint.',
  'Ultra-Low RAM & Lag-Free Engine: Cut idle memory under ~40 MB, lazy-mounted secondary tabs, eliminated 1-minute lag spikes, and sped up boot time.',
  'Smooth Resizing & Wardrobe: Throttled window resize and Wardrobe repaints so dragging or resizing the client stays smooth.',
  'Old PC & Linux Compatibility: Built Linux on Ubuntu 22.04 (GLIBC 2.35) with strict x86-64-v1 baseline + PyQt6 6.7.1 (runs on Intel Pentium B950, Core 2 Duo & older CPUs), Intel HD 2000 Qt GUI safeguards, and full Qt6 XCB installer + crash dialog.',
  'Reliable Auto-Updater: Locale-proof Windows PID swap & retry loops, GitHub rate-limit web release fallback, clean single-instance socket release before relaunch, and visible indeterminate download progress.',
  'Cracked Accounts: Offline profiles are now labeled as Cracked accounts across onboarding, account switcher, and settings.',
  'Mod Hub Upgrades: Added Read More project details with real icons & crisp globe link button, Installed-mod detection badges, and a Mod Hub instance selector dropdown.',
  'Home Scene & Premium Features: Added 1.21-style 3D Plains Village (Premium) & Instance Cover Art (Free), mouse-tracking idle character pose, free Discord Rich Presence, Premium Custom Discord Status & Spotify RPC with vinyl bar, full-surface RGB themes, and fixed Mojang cape preservation.',
  'Instances & Launcher Polish: Added 1-click custom instance images right in the Instances menu & editor, saved active instance selection across restarts, Settings Language selector, pre-launch idle confirmation + auto-Console redirect toggle, working X-button background tray mode, Safe Multiplayer Mode, and 1-Click Risky Mod Scanner.',
];

export interface ModHubEntry {
  id: string;
  slug: string;
  title: string;
  author: string;
  description: string;
  downloads: string;
  downloadsNum: number;
  category: string;
  sources: ('Modrinth' | 'CurseForge')[];
  accentFrom: string;
  accentTo: string;
  iconGlyph: string;
  bundledDefault?: boolean;
  serverRiskReason?: string;
}

export interface ThemePreset {
  id: string;
  name: string;
  bg: string;
  card: string;
  border: string;
  accent: string;
  accent2: string;
}

export const ARTWORK_POOL = [hero1214, worldTrial, worldCherry, worldWarped];
export const DEFAULT_AVATAR = playerAvatar;

export const THEME_PRESETS: ThemePreset[] = [
  {
    id: 'obsidian',
    name: 'LowCore Obsidian',
    bg: '#090C10',
    card: '#121721',
    border: '#1F2937',
    accent: '#10B981',
    accent2: '#06B6D4',
  },
  {
    id: 'oled',
    name: 'OLED Pitch',
    bg: '#040608',
    card: '#0C1017',
    border: '#1A2230',
    accent: '#10B981',
    accent2: '#22D3EE',
  },
  {
    id: 'cyan',
    name: 'Glacial Cyan',
    bg: '#070C12',
    card: '#101926',
    border: '#1E2D40',
    accent: '#06B6D4',
    accent2: '#34D399',
  },
  {
    id: 'forest',
    name: 'Deep Pine',
    bg: '#080E0B',
    card: '#101B16',
    border: '#1D3329',
    accent: '#34D399',
    accent2: '#14B8A6',
  },
];

export const MC_VERSION_OPTIONS = [
  '1.21.4',
  '1.21.5',
  '1.21.1',
  '1.21.8',
  '1.21.11',
  '26.1.2',
  '26.2',
  '26.3',
  '1.20.4',
  '1.19.4',
];

export const INITIAL_ACCOUNTS: AccountProfile[] = [
  {
    id: 'ms_kestrel',
    username: 'KestrelPlayz',
    type: 'Microsoft',
    avatar: playerAvatar,
  },
  {
    id: 'off_dev',
    username: 'LowCoreCracked',
    type: 'Cracked',
    avatar: playerAvatar,
  },
];

export const INITIAL_INSTANCES: LauncherInstance[] = [
  {
    id: 'inst-1214-fabric',
    name: '1.21.4 Fabric',
    subtitle: 'Emerald Performance Pack',
    version: '1.21.4',
    loader: 'Fabric',
    javaVersion: 'Java 21',
    ramMb: 4096,
    artwork: hero1214,
    tags: ['PvP', 'Low-End Boost', 'Survival'],
    description:
      'Flagship LowCore Fabric instance tuned for sub-8ms frame pacing on integrated GPUs and older laptops, with Safe Multiplayer defaults.',
    safeMultiplayer: true,
    lowEndBoost: true,
    mods: [
      { id: 'fabric-api', name: 'Fabric API', version: '0.115.1+1.21.4', author: 'modmuss50', fileName: 'fabric-api-0.115.1.jar', enabled: true, bundled: true },
      { id: 'sodium', name: 'Sodium', version: '0.6.9+mc1.21.4', author: 'jellysquid3', fileName: 'sodium-fabric-0.6.9.jar', enabled: true, bundled: true },
      { id: 'iris', name: 'Iris Shaders', version: '1.8.8+mc1.21.4', author: 'coderbot', fileName: 'iris-fabric-1.8.8.jar', enabled: true, bundled: true },
      { id: 'ferritecore', name: 'FerriteCore', version: '7.1.1-fabric', author: 'malte0811', fileName: 'ferritecore-7.1.1.jar', enabled: true, bundled: true },
      { id: 'entityculling', name: 'Entity Culling', version: '1.7.3-mc1.21.4', author: 'tr7zw', fileName: 'entityculling-1.7.3.jar', enabled: true, bundled: true },
      { id: 'lowcore-mod', name: 'LowCore Client Mod', version: '2.0.0+mc1.21.4', author: 'LowCore', fileName: 'lowcore-mc1.21.4-2.0.0.jar', enabled: true, bundled: true },
    ],
    shaders: [
      { id: 'sh-make-up', name: 'MakeUp Ultra Fast', version: '9.1b', author: 'XavierFST', fileName: 'MakeUp-UltraFast-9.1b.zip', enabled: true },
      { id: 'sh-comp', name: 'Complementary Unbound', version: 'r5.4', author: 'EminGT', fileName: 'ComplementaryUnbound_r5.4.zip', enabled: false },
    ],
    resourcePacks: [
      { id: 'rp-lowfire', name: 'LowCore Clean PvP 16x', version: '1.4', author: 'LowCore', fileName: 'LowCore-CleanPvP-16x.zip', enabled: true },
      { id: 'rp-darkui', name: 'Obsidian Compact GUI', version: '2.1', author: 'LowCore', fileName: 'Obsidian-Compact-GUI.zip', enabled: true },
    ],
    logs: [
      '[14:02:11] [LowCore/INFO]: Launching 1.21.4 Fabric (Java 21.0.6, 4096 MB Xmx, G1GC)',
      '[14:02:11] [LowCore/INFO]: Releasing launcher UI pixmap cache -> idle RAM trimmed to 48 MB',
      '[14:02:12] [main/INFO]: Loading Minecraft 1.21.4 with Fabric Loader 0.16.10',
      '[14:02:13] [main/INFO]: Loading 6 mods: fabric-api, sodium, iris, ferritecore, entityculling, lowcore',
      '[14:02:14] [Render thread/INFO]: Sodium renderer initialized (GL 4.6 Core, zero-alloc chunk builder)',
      '[14:02:15] [Render thread/INFO]: Safe Multiplayer Mode verified — 0 flagged anticheat mods active',
      '[14:02:18] [Render thread/INFO]: Sound engine started — Ready on title screen (4.2s boot)',
    ],
    analytics: {
      totalMinutes: 462,
      sessions: 14,
      activeDays: 9,
      serversJoined: 6,
      byDay: [
        { label: 'Mon', minutes: 48 },
        { label: 'Tue', minutes: 32 },
        { label: 'Wed', minutes: 65 },
        { label: 'Thu', minutes: 102 },
        { label: 'Fri', minutes: 84 },
        { label: 'Sat', minutes: 76 },
        { label: 'Sun', minutes: 55 },
      ],
      byHour: [
        { label: '08h', minutes: 12 },
        { label: '10h', minutes: 20 },
        { label: '12h', minutes: 38 },
        { label: '14h', minutes: 45 },
        { label: '16h', minutes: 64 },
        { label: '18h', minutes: 92 },
        { label: '20h', minutes: 118 },
        { label: '22h', minutes: 73 },
      ],
      trend2W: [
        { label: 'Nov 14', minutes: 24 },
        { label: 'Nov 15', minutes: 42 },
        { label: 'Nov 16', minutes: 0 },
        { label: 'Nov 17', minutes: 35 },
        { label: 'Nov 18', minutes: 58 },
        { label: 'Nov 19', minutes: 18 },
        { label: 'Nov 20', minutes: 64 },
        { label: 'Nov 21', minutes: 0 },
        { label: 'Nov 22', minutes: 49 },
        { label: 'Nov 23', minutes: 72 },
        { label: 'Nov 24', minutes: 28 },
        { label: 'Nov 25', minutes: 40 },
        { label: 'Nov 26', minutes: 32 },
        { label: 'Nov 27', minutes: 68 },
      ],
      trend1M: [
        { label: 'W1', minutes: 95 },
        { label: 'W2', minutes: 128 },
        { label: 'W3', minutes: 110 },
        { label: 'W4', minutes: 129 },
      ],
      trend3M: [
        { label: 'Sep', minutes: 310 },
        { label: 'Oct', minutes: 418 },
        { label: 'Nov', minutes: 462 },
      ],
    },
  },
  {
    id: 'inst-262-fabric',
    name: '26.2 Fabric',
    subtitle: 'Trial Vaults & PvP',
    version: '26.2',
    loader: 'Fabric',
    javaVersion: 'Java 21',
    ramMb: 4096,
    artwork: worldTrial,
    tags: ['PvP', 'Arena', 'Safe Multiplayer'],
    description:
      'Latest 26.2 release profile with bundled lowcore-mc26.2.jar, crisp combat HUD presets, and zero packet-altering mods.',
    safeMultiplayer: true,
    lowEndBoost: true,
    mods: [
      { id: 'fabric-api', name: 'Fabric API', version: '0.120.0+26.2', author: 'modmuss50', fileName: 'fabric-api-0.120.0.jar', enabled: true, bundled: true },
      { id: 'sodium', name: 'Sodium', version: '0.6.12+mc26.2', author: 'jellysquid3', fileName: 'sodium-0.6.12.jar', enabled: true, bundled: true },
      { id: 'ferritecore', name: 'FerriteCore', version: '7.2.0', author: 'malte0811', fileName: 'ferritecore-7.2.0.jar', enabled: true, bundled: true },
      { id: 'lowcore-mod', name: 'LowCore Client Mod', version: '2.0.0+mc26.2', author: 'LowCore', fileName: 'lowcore-mc26.2-2.0.0.jar', enabled: true, bundled: true },
    ],
    shaders: [],
    resourcePacks: [
      { id: 'rp-copper', name: 'Tuff & Copper Crisp 16x', version: '1.0', author: 'LowCore', fileName: 'Tuff-Copper-16x.zip', enabled: true },
    ],
    logs: [
      '[19:11:04] [LowCore/INFO]: Launching 26.2 Fabric with Safe Multiplayer Mode',
      '[19:11:08] [Render thread/INFO]: Connected to arena.example.net (21 ms)',
    ],
    analytics: {
      totalMinutes: 185,
      sessions: 6,
      activeDays: 4,
      serversJoined: 3,
      byDay: [
        { label: 'Mon', minutes: 20 },
        { label: 'Tue', minutes: 0 },
        { label: 'Wed', minutes: 35 },
        { label: 'Thu', minutes: 54 },
        { label: 'Fri', minutes: 42 },
        { label: 'Sat', minutes: 34 },
        { label: 'Sun', minutes: 0 },
      ],
      byHour: [
        { label: '08h', minutes: 0 },
        { label: '10h', minutes: 10 },
        { label: '12h', minutes: 15 },
        { label: '14h', minutes: 22 },
        { label: '16h', minutes: 36 },
        { label: '18h', minutes: 48 },
        { label: '20h', minutes: 34 },
        { label: '22h', minutes: 20 },
      ],
      trend2W: [
        { label: 'Nov 14', minutes: 0 },
        { label: 'Nov 15', minutes: 22 },
        { label: 'Nov 16', minutes: 0 },
        { label: 'Nov 17', minutes: 18 },
        { label: 'Nov 18', minutes: 0 },
        { label: 'Nov 19', minutes: 34 },
        { label: 'Nov 20', minutes: 0 },
        { label: 'Nov 21', minutes: 25 },
        { label: 'Nov 22', minutes: 0 },
        { label: 'Nov 23', minutes: 30 },
        { label: 'Nov 24', minutes: 16 },
        { label: 'Nov 25', minutes: 0 },
        { label: 'Nov 26', minutes: 20 },
        { label: 'Nov 27', minutes: 20 },
      ],
      trend1M: [
        { label: 'W1', minutes: 32 },
        { label: 'W2', minutes: 48 },
        { label: 'W3', minutes: 55 },
        { label: 'W4', minutes: 50 },
      ],
      trend3M: [
        { label: 'Sep', minutes: 45 },
        { label: 'Oct', minutes: 120 },
        { label: 'Nov', minutes: 185 },
      ],
    },
  },
  {
    id: 'inst-1211-neoforge',
    name: '1.21.1 NeoForge',
    subtitle: 'Alpine Survival SMP',
    version: '1.21.1',
    loader: 'NeoForge',
    javaVersion: 'Java 21',
    ramMb: 6144,
    artwork: worldCherry,
    tags: ['Survival', 'SMP', 'Shaders'],
    description:
      'Long-term modded survival profile built on NeoForge 21.1 with balanced memory allocation and scenic shader support.',
    safeMultiplayer: true,
    lowEndBoost: true,
    mods: [
      { id: 'sodium', name: 'Sodium', version: '0.6.5-neoforge', author: 'jellysquid3', fileName: 'sodium-neoforge-0.6.5.jar', enabled: true, bundled: true },
      { id: 'iris', name: 'Iris Shaders', version: '1.8.4-neoforge', author: 'coderbot', fileName: 'iris-neoforge-1.8.4.jar', enabled: true },
      { id: 'ferritecore', name: 'FerriteCore', version: '7.0.2-neoforge', author: 'malte0811', fileName: 'ferritecore-7.0.2.jar', enabled: true, bundled: true },
    ],
    shaders: [
      { id: 'sh-photon', name: 'Photon Lite', version: '1.0a', author: 'sixthsurge', fileName: 'Photon-Lite-1.0a.zip', enabled: true },
    ],
    resourcePacks: [],
    logs: [
      '[16:40:22] [LowCore/INFO]: Launching 1.21.1 NeoForge (6144 MB Xmx)',
      '[16:40:29] [Render thread/INFO]: World "Alpine Ridge" loaded in 2.8s',
    ],
    analytics: {
      totalMinutes: 318,
      sessions: 9,
      activeDays: 6,
      serversJoined: 2,
      byDay: [
        { label: 'Mon', minutes: 30 },
        { label: 'Tue', minutes: 45 },
        { label: 'Wed', minutes: 20 },
        { label: 'Thu', minutes: 38 },
        { label: 'Fri', minutes: 60 },
        { label: 'Sat', minutes: 85 },
        { label: 'Sun', minutes: 40 },
      ],
      byHour: [
        { label: '08h', minutes: 0 },
        { label: '10h', minutes: 24 },
        { label: '12h', minutes: 40 },
        { label: '14h', minutes: 58 },
        { label: '16h', minutes: 74 },
        { label: '18h', minutes: 52 },
        { label: '20h', minutes: 48 },
        { label: '22h', minutes: 22 },
      ],
      trend2W: [
        { label: 'Nov 14', minutes: 15 },
        { label: 'Nov 15', minutes: 30 },
        { label: 'Nov 16', minutes: 45 },
        { label: 'Nov 17', minutes: 0 },
        { label: 'Nov 18', minutes: 28 },
        { label: 'Nov 19', minutes: 20 },
        { label: 'Nov 20', minutes: 35 },
        { label: 'Nov 21', minutes: 12 },
        { label: 'Nov 22', minutes: 40 },
        { label: 'Nov 23', minutes: 52 },
        { label: 'Nov 24', minutes: 0 },
        { label: 'Nov 25', minutes: 18 },
        { label: 'Nov 26', minutes: 23 },
        { label: 'Nov 27', minutes: 0 },
      ],
      trend1M: [
        { label: 'W1', minutes: 74 },
        { label: 'W2', minutes: 82 },
        { label: 'W3', minutes: 90 },
        { label: 'W4', minutes: 72 },
      ],
      trend3M: [
        { label: 'Sep', minutes: 240 },
        { label: 'Oct', minutes: 280 },
        { label: 'Nov', minutes: 318 },
      ],
    },
  },
  {
    id: 'inst-1204-forge',
    name: '1.20.4 Forge',
    subtitle: 'Obsidian Tech Lab',
    version: '1.20.4',
    loader: 'Forge',
    javaVersion: 'Java 17',
    ramMb: 4096,
    artwork: worldWarped,
    tags: ['Technical', 'Low-End Boost', 'Creative'],
    description:
      'Classic Forge 49.1 workspace configured with lean heap flags and instant singleplayer chunk loading.',
    safeMultiplayer: true,
    lowEndBoost: true,
    mods: [
      { id: 'embeddium', name: 'Embeddium', version: '0.3.18+mc1.20.4', author: 'embeddedt', fileName: 'embeddium-0.3.18.jar', enabled: true, bundled: true },
      { id: 'ferritecore', name: 'FerriteCore', version: '6.0.3-forge', author: 'malte0811', fileName: 'ferritecore-6.0.3.jar', enabled: true, bundled: true },
    ],
    shaders: [],
    resourcePacks: [],
    logs: [
      '[11:18:02] [LowCore/INFO]: Launching 1.20.4 Forge (Java 17.0.12, 4096 MB Xmx)',
      '[11:18:09] [Render thread/INFO]: Ready — 144 FPS locked',
    ],
    analytics: {
      totalMinutes: 142,
      sessions: 5,
      activeDays: 4,
      serversJoined: 1,
      byDay: [
        { label: 'Mon', minutes: 18 },
        { label: 'Tue', minutes: 24 },
        { label: 'Wed', minutes: 0 },
        { label: 'Thu', minutes: 30 },
        { label: 'Fri', minutes: 22 },
        { label: 'Sat', minutes: 48 },
        { label: 'Sun', minutes: 0 },
      ],
      byHour: [
        { label: '08h', minutes: 0 },
        { label: '10h', minutes: 14 },
        { label: '12h', minutes: 26 },
        { label: '14h', minutes: 32 },
        { label: '16h', minutes: 38 },
        { label: '18h', minutes: 20 },
        { label: '20h', minutes: 12 },
        { label: '22h', minutes: 0 },
      ],
      trend2W: [
        { label: 'Nov 14', minutes: 18 },
        { label: 'Nov 15', minutes: 0 },
        { label: 'Nov 16', minutes: 22 },
        { label: 'Nov 17', minutes: 0 },
        { label: 'Nov 18', minutes: 30 },
        { label: 'Nov 19', minutes: 0 },
        { label: 'Nov 20', minutes: 16 },
        { label: 'Nov 21', minutes: 0 },
        { label: 'Nov 22', minutes: 28 },
        { label: 'Nov 23', minutes: 0 },
        { label: 'Nov 24', minutes: 14 },
        { label: 'Nov 25', minutes: 0 },
        { label: 'Nov 26', minutes: 14 },
        { label: 'Nov 27', minutes: 0 },
      ],
      trend1M: [
        { label: 'W1', minutes: 28 },
        { label: 'W2', minutes: 40 },
        { label: 'W3', minutes: 36 },
        { label: 'W4', minutes: 38 },
      ],
      trend3M: [
        { label: 'Sep', minutes: 90 },
        { label: 'Oct', minutes: 115 },
        { label: 'Nov', minutes: 142 },
      ],
    },
  },
];

export const MOD_HUB_CATEGORIES = [
  'All',
  'Optimization',
  'Library',
  'PvP',
  'Visuals',
  'Utility',
  'World Gen',
  'Storage',
  'Technology',
  'Decoration',
];

export const MOD_HUB_CATALOG: ModHubEntry[] = [
  {
    id: 'fabric-api',
    slug: 'fabric-api',
    title: 'Fabric API',
    author: 'modmuss50',
    description: 'Lightweight modular API providing essential hooks and intercompatibility for Fabric mods.',
    downloads: '218.6M',
    downloadsNum: 218600000,
    category: 'Library',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#334155',
    accentTo: '#1E293B',
    iconGlyph: 'FA',
    bundledDefault: true,
  },
  {
    id: 'sodium',
    slug: 'sodium',
    title: 'Sodium',
    author: 'jellysquid3',
    description: 'Modern OpenGL rendering engine replacement delivering massive FPS gains and smoother frame times.',
    downloads: '195.7M',
    downloadsNum: 195700000,
    category: 'Optimization',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#065F46',
    accentTo: '#10B981',
    iconGlyph: 'Na',
    bundledDefault: true,
  },
  {
    id: 'iris',
    slug: 'iris',
    title: 'Iris Shaders',
    author: 'coderbot',
    description: 'High-performance shader loader built to work seamlessly alongside Sodium with minimal overhead.',
    downloads: '152.6M',
    downloadsNum: 152600000,
    category: 'Visuals',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#0E7490',
    accentTo: '#06B6D4',
    iconGlyph: 'IR',
    bundledDefault: true,
  },
  {
    id: 'entityculling',
    slug: 'entityculling',
    title: 'Entity Culling',
    author: 'tr7zw',
    description: 'Uses async path-tracing to skip rendering hidden block entities and mobs behind solid walls.',
    downloads: '94.3M',
    downloadsNum: 94300000,
    category: 'Optimization',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#1E293B',
    accentTo: '#334155',
    iconGlyph: 'EC',
    bundledDefault: true,
  },
  {
    id: 'ferritecore',
    slug: 'ferrite-core',
    title: 'FerriteCore',
    author: 'malte0811',
    description: 'Drastically cuts Minecraft heap memory usage by deduplicating blockstate and model tables.',
    downloads: '112.4M',
    downloadsNum: 112400000,
    category: 'Optimization',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#115E59',
    accentTo: '#0D9488',
    iconGlyph: 'Fe',
    bundledDefault: true,
  },
  {
    id: 'cloth-config',
    slug: 'cloth-config',
    title: 'Cloth Config API',
    author: 'shedaniel',
    description: 'Client configuration screen library used across hundreds of utility and visual mods.',
    downloads: '138.2M',
    downloadsNum: 138200000,
    category: 'Library',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#365314',
    accentTo: '#65A30D',
    iconGlyph: 'CC',
  },
  {
    id: 'immediatelyfast',
    slug: 'immediatelyfast',
    title: 'ImmediatelyFast',
    author: 'RK_01',
    description: 'Accelerates immediate-mode HUD, entity, and container rendering for higher low-end FPS.',
    downloads: '39.8M',
    downloadsNum: 39800000,
    category: 'Optimization',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#0F766E',
    accentTo: '#14B8A6',
    iconGlyph: 'IF',
  },
  {
    id: 'dynamic-fps',
    slug: 'dynamic-fps',
    title: 'Dynamic FPS',
    author: 'juliand665',
    description: 'Automatically throttles GPU and CPU usage whenever Minecraft is minimized or unfocused.',
    downloads: '46.1M',
    downloadsNum: 46100000,
    category: 'Utility',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#155E75',
    accentTo: '#0891B2',
    iconGlyph: 'DF',
  },
  {
    id: 'debugify',
    slug: 'debugify',
    title: 'Debugify',
    author: 'isXander',
    description: 'Patches vanilla client and server bug tracker issues across input, movement, and rendering.',
    downloads: '24.5M',
    downloadsNum: 24500000,
    category: 'Optimization',
    sources: ['Modrinth'],
    accentFrom: '#78350F',
    accentTo: '#D97706',
    iconGlyph: 'DB',
    serverRiskReason:
      'Patches vanilla movement, input, and hit-delay bugs — frequently flagged by anticheats or disallowed on multiplayer servers.',
  },
  {
    id: 'badoptimizations',
    slug: 'badoptimizations',
    title: 'BadOptimizations',
    author: 'thosea',
    description: 'Micro-optimizes client tick updates, lightmap checks, and sky rendering loops.',
    downloads: '11.2M',
    downloadsNum: 11200000,
    category: 'Optimization',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#7C2D12',
    accentTo: '#EA580C',
    iconGlyph: 'BO',
    serverRiskReason:
      'Modifies client tick & update loops; some competitive multiplayer servers disallow or flag tick-altering mods.',
  },
  {
    id: 'appleskin',
    slug: 'appleskin',
    title: 'AppleSkin',
    author: 'squeek502',
    description: 'Displays food saturation, exhaustion, and potential hunger restoration cleanly on the HUD.',
    downloads: '126.9M',
    downloadsNum: 126900000,
    category: 'PvP',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#7F1D1D',
    accentTo: '#DC2626',
    iconGlyph: 'AS',
  },
  {
    id: 'terralith',
    slug: 'terralith',
    title: 'Terralith',
    author: 'StardustLabs',
    description: 'Adds 95+ redesigned vanilla-block biomes, canyons, and alpine peaks with zero extra block IDs.',
    downloads: '32.4M',
    downloadsNum: 32400000,
    category: 'World Gen',
    sources: ['Modrinth', 'CurseForge'],
    accentFrom: '#14532D',
    accentTo: '#16A34A',
    iconGlyph: 'TL',
  },
];

export function formatMinutes(mins: number): string {
  const m = Math.max(0, Math.round(mins));
  const h = Math.floor(m / 60);
  const rem = m % 60;
  if (h > 0) return `${h}h ${rem}m`;
  return `${rem}m`;
}
