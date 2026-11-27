import React, { useState } from 'react';
import { formatMinutes } from '../data/launcherData';

interface BarDatum {
  label: string;
  minutes: number;
}

interface EmeraldBarChartProps {
  data: BarDatum[];
  height?: number;
}

export const EmeraldBarChart: React.FC<EmeraldBarChartProps> = ({ data, height = 200 }) => {
  const [hoveredIdx, setHoveredIdx] = useState<number | null>(null);

  const maxVal = Math.max(...data.map((d) => d.minutes), 0);
  const scaleMax = maxVal > 0 ? Math.max(30, Math.ceil(maxVal / 20) * 20) : 60;
  const midVal = Math.round(scaleMax / 2);

  const fmtAxis = (v: number) => (v >= 60 && v % 60 === 0 ? `${v / 60}h` : `${v}m`);

  return (
    <div className="relative select-none" style={{ height }}>
      {/* Y-Axis gridlines */}
      <div className="absolute inset-x-0 top-6 bottom-7 flex flex-col justify-between pointer-events-none">
        {[scaleMax, midVal, 0].map((tick) => (
          <div key={tick} className="flex items-center gap-3">
            <span className="w-8 text-right text-[11px] font-mono tabular-nums text-[#64748B] shrink-0">
              {fmtAxis(tick)}
            </span>
            <div className="flex-1 h-px bg-[#1F2937]/80" />
          </div>
        ))}
      </div>

      {/* Bars */}
      <div className="absolute inset-y-0 left-11 right-2 top-6 bottom-0 flex items-end justify-between gap-1.5">
        {data.map((item, idx) => {
          const pct = item.minutes > 0 ? Math.max(6, (item.minutes / scaleMax) * 100) : 3;
          const isHovered = hoveredIdx === idx;
          const showLabel =
            data.length <= 10 || idx % 2 === 0 || idx === data.length - 1;

          return (
            <div
              key={`${item.label}-${idx}`}
              onMouseEnter={() => setHoveredIdx(idx)}
              onMouseLeave={() => setHoveredIdx(null)}
              className="relative flex-1 h-full flex flex-col items-center justify-end pb-7 group cursor-pointer"
            >
              {/* Dark pill hover tooltip */}
              {isHovered && (
                <div
                  className="absolute -top-1 left-1/2 -translate-x-1/2 z-20 whitespace-nowrap px-2.5 py-1 rounded-full bg-[#090C10] border border-[#10B981]/60 text-[11px] font-mono tabular-nums text-[#F8FAFC] shadow-lg pointer-events-none"
                >
                  <span className="text-[#94A3B8] mr-1.5">{item.label}</span>
                  <span className="text-[#10B981] font-semibold">
                    {formatMinutes(item.minutes)}
                  </span>
                </div>
              )}

              <div className="w-full h-full flex items-end justify-center pt-4">
                <div
                  className="w-full max-w-[34px] rounded-t-md transition-all duration-150"
                  style={{
                    height: `${pct}%`,
                    background:
                      item.minutes > 0
                        ? 'linear-gradient(180deg, var(--lc-accent-2, #06B6D4) 0%, var(--lc-accent, #10B981) 100%)'
                        : '#1E293B',
                    opacity: hoveredIdx !== null && !isHovered ? 0.55 : 1,
                    transform: isHovered ? 'translateY(-2px)' : 'translateY(0)',
                  }}
                />
              </div>

              <span
                className={`absolute bottom-0 text-[10px] font-mono tabular-nums whitespace-nowrap transition-colors ${
                  isHovered ? 'text-[#F8FAFC]' : 'text-[#64748B]'
                }`}
              >
                {showLabel ? item.label : ''}
              </span>
            </div>
          );
        })}
      </div>
    </div>
  );
};
