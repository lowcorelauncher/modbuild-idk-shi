import React, { useEffect, useRef } from 'react';

export interface LagSlayerBurstEvent {
  id: number;
  mode: 'launch' | 'optimize';
  subtitle: string;
}

interface LagSlayerOverlayProps {
  burst: LagSlayerBurstEvent | null;
  accentHex?: string;
  onComplete: (id: number) => void;
}

interface BurstParticle {
  vx: number;
  vy: number;
  size: number;
  kind: 0 | 1 | 2 | 3; // 0 = red LAG debris, 1 = accent spark, 2 = white/gold flash, 3 = rising +FPS word
  colorIdx: number;
  spin: number;
  rot0: number;
  wordIdx: number;
}

const TAG_WORDS = ['+FPS', '0 MS', 'CLEAN', 'BOOST!'];

export const LagSlayerOverlay: React.FC<LagSlayerOverlayProps> = ({
  burst,
  accentHex = '#10B981',
  onComplete,
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const logoRef = useRef<HTMLImageElement | null>(null);
  const onCompleteRef = useRef(onComplete);
  onCompleteRef.current = onComplete;

  useEffect(() => {
    const img = new Image();
    img.src = '/downloads/assets/logo.png';
    img.onload = () => {
      logoRef.current = img;
    };
  }, []);

  useEffect(() => {
    if (!burst) return;
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const particles: BurstParticle[] = [];
    for (let i = 0; i < 42; i++) {
      let ang = (i / 42) * Math.PI * 2 + (Math.random() - 0.5) * 0.28;
      let spd = 240 + Math.random() * 280;
      let size = 6 + Math.random() * 7;
      let kind: 0 | 1 | 2 | 3 = 1;
      if (i < 18) {
        kind = 0;
        spd = 190 + Math.random() * 250;
        size = 7 + Math.random() * 7;
      } else if (i < 38) {
        kind = i % 2 === 0 ? 1 : 2;
        spd = 260 + Math.random() * 320;
        size = 4 + Math.random() * 5;
      } else {
        kind = 3;
        ang = -Math.PI * 0.5 + (Math.random() - 0.5) * 1.6;
        spd = 140 + Math.random() * 80;
        size = 11;
      }
      particles.push({
        vx: Math.cos(ang) * spd,
        vy: Math.sin(ang) * spd - (kind === 0 || kind === 3 ? 35 : 0),
        size,
        kind,
        colorIdx: i % 3,
        spin: (Math.random() - 0.5) * 14,
        rot0: Math.random() * Math.PI * 2,
        wordIdx: i % 4,
      });
    }

    const durationMs = burst.mode === 'optimize' ? 1220 : 1300;
    const t0 = performance.now();
    let rafId = 0;

    const resize = () => {
      const parent = canvas.parentElement;
      const w = parent ? parent.clientWidth : window.innerWidth;
      const h = parent ? parent.clientHeight : window.innerHeight;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      canvas.width = Math.max(1, Math.floor(w * dpr));
      canvas.height = Math.max(1, Math.floor(h * dpr));
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };
    resize();

    const drawLogo = (
      cx: number,
      cy: number,
      size: number,
      angleRad: number,
      alpha: number
    ) => {
      if (alpha <= 0.01) return;
      ctx.save();
      ctx.globalAlpha = Math.max(0, Math.min(1, alpha));
      ctx.translate(cx, cy);
      if (Math.abs(angleRad) > 0.002) ctx.rotate(angleRad);
      const half = size * 0.5;
      const img = logoRef.current;
      if (img && img.complete && img.naturalWidth > 0) {
        ctx.drawImage(img, -half, -half, size, size);
      } else {
        ctx.beginPath();
        ctx.moveTo(0, -half);
        ctx.lineTo(half * 0.86, -half * 0.42);
        ctx.lineTo(half * 0.68, half * 0.52);
        ctx.lineTo(0, half);
        ctx.lineTo(-half * 0.68, half * 0.52);
        ctx.lineTo(-half * 0.86, -half * 0.42);
        ctx.closePath();
        ctx.fillStyle = accentHex;
        ctx.fill();
        ctx.lineWidth = 2.4;
        ctx.strokeStyle = 'rgba(255,255,255,0.9)';
        ctx.stroke();
      }
      ctx.restore();
    };

    const drawRoundedRect = (
      x: number,
      y: number,
      w: number,
      h: number,
      r: number
    ) => {
      ctx.beginPath();
      ctx.roundRect(x, y, w, h, r);
    };

    const frame = (now: number) => {
      const parent = canvas.parentElement;
      const w = parent ? parent.clientWidth : window.innerWidth;
      const h = parent ? parent.clientHeight : window.innerHeight;
      const t = Math.min(1, (now - t0) / durationMs);

      ctx.clearRect(0, 0, w, h);

      const impactT = 0.28;
      const globalFade = t < 0.8 ? 1 : Math.max(0, (1 - t) / 0.2);

      let cx = w * 0.5;
      let cy = h * 0.43;
      if (t >= impactT && t <= impactT + 0.14) {
        const shakeK = 1 - (t - impactT) / 0.14;
        cx += Math.sin(t * 170) * 7.5 * shakeK;
        cy += Math.cos(t * 210) * 5.5 * shakeK;
      }

      ctx.save();
      ctx.globalAlpha = globalFade;

      if (t < impactT) {
        const u = t / impactT;
        const easeIn = u * u * (3 - 2 * u);
        const lx = cx + Math.sin(t * 120) * (3.5 + 3.5 * u);
        const ly = cy + Math.cos(t * 95) * (2.5 + 2.5 * u);

        // Glitch bars
        const bars = [
          [-68, -22, 44],
          [36, -12, 48],
          [-54, 18, 56],
        ];
        bars.forEach(([gx, gy, gw], gi) => {
          ctx.fillStyle = `rgba(239,68,68,${(0.4 + 0.4 * Math.sin(t * 40 + gi)).toFixed(2)})`;
          ctx.fillRect(lx + gx + Math.sin(t * 80 + gi) * 6, ly + gy, gw, 5);
        });

        // Jittering red LAG cube
        drawRoundedRect(lx - 66, ly - 32, 132, 64, 10);
        ctx.fillStyle = 'rgba(48,12,16,0.92)';
        ctx.fill();
        ctx.lineWidth = 2.5;
        ctx.strokeStyle = 'rgba(248,113,113,0.95)';
        ctx.stroke();

        ctx.textAlign = 'center';
        ctx.textBaseline = 'middle';
        ctx.font = '900 26px Inter, system-ui, sans-serif';
        ctx.fillStyle = '#FF4D4F';
        ctx.fillText('LAG', lx, ly - 5);
        ctx.font = '800 10px Inter, system-ui, sans-serif';
        ctx.fillStyle = '#FCA5A5';
        ctx.fillText('999ms · STUTTER', lx, ly + 17);

        // Incoming LowCore logo with trail ghosts
        const sx = burst.mode === 'optimize' ? cx - 260 : cx;
        const sy = burst.mode === 'optimize' ? cy - 135 : cy - 220;
        const startAng = burst.mode === 'optimize' ? -0.42 : -Math.PI;
        const endAng = burst.mode === 'optimize' ? 0.1 : 0;
        const strikeEase = u * u * u;
        const mx = sx + (cx - sx) * strikeEase;
        const my = sy + (cy - sy) * strikeEase;
        const ang = startAng + (endAng - startAng) * easeIn;

        for (const g of [3, 2, 1]) {
          const gt = Math.max(0, u - g * 0.075);
          const ge = gt * gt * gt;
          drawLogo(
            sx + (cx - sx) * ge,
            sy + (cy - sy) * ge,
            76 - g * 6,
            ang * 0.8,
            0.22 * (4 - g) * globalFade
          );
        }
        drawLogo(mx, my, 84 + 10 * u, ang, globalFade);
      } else {
        const dt = (t - impactT) / (1 - impactT);
        const elapsedBlast = ((t - impactT) * durationMs) / 1000;

        // Flash + slash beam
        if (dt < 0.24) {
          const fk = 1 - dt / 0.24;
          ctx.beginPath();
          ctx.arc(cx, cy, 190 * (1 - 0.3 * fk), 0, Math.PI * 2);
          ctx.fillStyle = accentHex;
          ctx.save();
          ctx.globalAlpha = 0.28 * fk * globalFade;
          ctx.fill();
          ctx.restore();

          if (burst.mode === 'optimize') {
            ctx.save();
            ctx.translate(cx, cy);
            ctx.rotate(-0.49);
            const bw = 420 * (0.5 + 0.5 * (1 - fk));
            drawRoundedRect(-bw * 0.5, -4 * fk, bw, 8 * fk, 4);
            ctx.fillStyle = `rgba(255,255,255,${(0.9 * fk).toFixed(2)})`;
            ctx.fill();
            ctx.restore();
          }
        }

        // Shockwave rings
        [
          { off: 0, col: accentHex, w0: 5 },
          { off: 0.04, col: '#FFFFFF', w0: 3 },
        ].forEach(({ off, col, w0 }) => {
          const rk = Math.max(0, Math.min(1, (dt - off) / 0.65));
          if (rk > 0 && rk < 1) {
            const easeR = 1 - Math.pow(1 - rk, 3);
            const rad = 26 + 275 * easeR;
            ctx.save();
            ctx.globalAlpha = Math.pow(1 - rk, 1.4) * globalFade;
            ctx.beginPath();
            ctx.arc(cx, cy, rad, 0, Math.PI * 2);
            ctx.lineWidth = Math.max(1, w0 * (1 - rk));
            ctx.strokeStyle = col;
            ctx.stroke();
            ctx.restore();
          }
        });

        // Shattered "LA" / "G" halves
        if (dt < 0.55) {
          const hk = dt / 0.55;
          const ha = Math.pow(1 - hk, 1.5) * globalFade;
          for (const [side, txt] of [
            [-1, 'LA'],
            [1, 'G'],
          ] as const) {
            ctx.save();
            ctx.globalAlpha = ha;
            ctx.translate(cx + side * (26 + 165 * hk), cy + 12 * hk + 95 * hk * hk);
            ctx.rotate(side * 0.72 * hk);
            drawRoundedRect(-30, -24, 60, 48, 7);
            ctx.fillStyle = 'rgba(48,12,16,0.9)';
            ctx.fill();
            ctx.lineWidth = 2;
            ctx.strokeStyle = '#F87171';
            ctx.stroke();
            ctx.textAlign = 'center';
            ctx.textBaseline = 'middle';
            ctx.font = '900 24px Inter, system-ui, sans-serif';
            ctx.fillStyle = '#FF4D4F';
            ctx.fillText(txt, 0, 1);
            ctx.restore();
          }
        }

        // Particles & +FPS words
        const redCols = ['#EF4444', '#DC2626', '#F87171'];
        const sparkCols = [accentHex, '#FBBF24', '#38BDF8'];
        for (const pt of particles) {
          const drag = 1 - 0.34 * Math.min(1, dt);
          const px = cx + pt.vx * elapsedBlast * drag;
          const py =
            cy +
            pt.vy * elapsedBlast * drag +
            (pt.kind === 0 ? 260 : 75) * elapsedBlast * elapsedBlast;
          const lifeA = Math.max(0, 1 - dt / (pt.kind === 0 ? 0.88 : 0.96));
          if (lifeA <= 0.02) continue;
          ctx.save();
          ctx.globalAlpha = lifeA * globalFade;
          if (pt.kind === 3) {
            ctx.font = '900 13px Inter, system-ui, sans-serif';
            ctx.textAlign = 'center';
            ctx.fillStyle = 'rgba(0,0,0,0.75)';
            ctx.fillText(TAG_WORDS[pt.wordIdx], px + 1, py + 1.5);
            ctx.fillStyle = pt.wordIdx % 2 === 0 ? '#4ADE80' : '#FDE047';
            ctx.fillText(TAG_WORDS[pt.wordIdx], px, py);
          } else if (pt.kind === 0) {
            ctx.translate(px, py);
            ctx.rotate(pt.rot0 + pt.spin * elapsedBlast);
            ctx.fillStyle = redCols[pt.colorIdx % 3];
            drawRoundedRect(-pt.size * 0.5, -pt.size * 0.5, pt.size, pt.size, 2);
            ctx.fill();
          } else {
            ctx.beginPath();
            const r = (pt.size * (0.45 + 0.55 * lifeA)) * 0.5;
            ctx.arc(px, py, r, 0, Math.PI * 2);
            ctx.fillStyle = pt.kind === 2 ? '#FFFFFF' : sparkCols[pt.colorIdx % 3];
            ctx.fill();
          }
          ctx.restore();
        }

        // Heroic pulsing LowCore logo + aura
        const logoScale =
          dt < 0.25
            ? 1.28 - 0.28 * (1 - Math.sin((dt / 0.25) * Math.PI * 0.5))
            : 1 + 0.04 * Math.sin(dt * 10);
        const logoSz = 92 * logoScale;
        ctx.save();
        ctx.globalAlpha = 0.22 * globalFade;
        ctx.beginPath();
        ctx.arc(cx, cy, logoSz * 0.7, 0, Math.PI * 2);
        ctx.fillStyle = accentHex;
        ctx.fill();
        ctx.globalAlpha = 0.82 * globalFade;
        ctx.lineWidth = 2.4;
        ctx.strokeStyle = accentHex;
        ctx.stroke();
        ctx.restore();

        drawLogo(cx, cy, logoSz, 0, globalFade);

        // Victory badge
        const pillT = Math.min(1, dt / 0.24);
        const pillY = cy + 68 + (1 - pillT) * 14;
        ctx.save();
        ctx.globalAlpha = pillT * globalFade;
        ctx.font = '800 12px Inter, system-ui, sans-serif';
        const tw = ctx.measureText(burst.subtitle).width;
        const pw = Math.max(210, tw + 42);
        drawRoundedRect(cx - pw * 0.5, pillY, pw, 34, 17);
        ctx.fillStyle = 'rgba(13,17,24,0.92)';
        ctx.fill();
        ctx.lineWidth = 1.6;
        ctx.strokeStyle = accentHex;
        ctx.stroke();
        ctx.fillStyle = '#F8FAFC';
        ctx.textAlign = 'center';
        ctx.textBaseline = 'middle';
        ctx.fillText(burst.subtitle, cx, pillY + 17);
        ctx.restore();
      }

      ctx.restore();

      if (t >= 1) {
        onCompleteRef.current(burst.id);
        return;
      }
      rafId = window.requestAnimationFrame(frame);
    };

    rafId = window.requestAnimationFrame(frame);
    return () => {
      window.cancelAnimationFrame(rafId);
    };
  }, [burst, accentHex]);

  if (!burst) return null;

  return (
    <canvas
      ref={canvasRef}
      aria-hidden="true"
      className="pointer-events-none fixed inset-0 z-[70] w-full h-full"
    />
  );
};
