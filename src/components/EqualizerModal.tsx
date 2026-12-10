import React from 'react';
import { X } from 'lucide-react';
import { EQ_PRESETS, useEdith } from '../context/EdithContext';

const BAND_LABELS = ['60Hz', '230Hz', '910Hz', '3.6kHz', '14kHz'];

export const EqualizerModal: React.FC = () => {
  const { equalizerOpen, setEqualizerOpen, settings, updateEqualizer } = useEdith();
  if (!equalizerOpen) return null;

  const eq = settings.equalizer;

  const handleBandChange = (idx: number, val: number) => {
    const nextBands = [...eq.bands] as [number, number, number, number, number];
    nextBands[idx] = val;
    updateEqualizer({ ...eq, preset: 'Custom', bands: nextBands });
  };

  return (
    <div
      className="fixed inset-0 z-[60] bg-black/70 backdrop-blur-sm flex items-end sm:items-center justify-center p-4"
      onClick={() => setEqualizerOpen(false)}
    >
      <div
        className="w-full max-w-md rounded-3xl bg-[var(--bg-surface)] border border-[var(--border-subtle)] p-5 space-y-4"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between">
          <div>
            <h3 className="font-display text-base font-bold text-[var(--text-primary)]">
              5-Band Equalizer
            </h3>
            <p className="text-xs text-[var(--text-muted)]">Real-time local audio frequency shaping</p>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => updateEqualizer({ ...eq, enabled: !eq.enabled })}
              className={`px-3 py-1 rounded-full text-xs font-semibold ${
                eq.enabled
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'bg-[var(--bg-elevated)] text-[var(--text-muted)]'
              }`}
            >
              {eq.enabled ? 'ON' : 'OFF'}
            </button>
            <button
              type="button"
              onClick={() => setEqualizerOpen(false)}
              className="p-1 text-[var(--text-muted)]"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        <div className="flex gap-1.5 overflow-x-auto no-scrollbar pb-1">
          {Object.keys(EQ_PRESETS).map((preset) => (
            <button
              key={preset}
              type="button"
              onClick={() =>
                updateEqualizer({
                  enabled: true,
                  preset,
                  bands: [...EQ_PRESETS[preset]] as [number, number, number, number, number],
                })
              }
              className={`px-3 py-1.5 rounded-xl text-xs font-semibold whitespace-nowrap ${
                eq.preset === preset
                  ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                  : 'bg-[var(--bg-elevated)] text-[var(--text-secondary)]'
              }`}
            >
              {preset}
            </button>
          ))}
        </div>

        <div className="space-y-3 pt-1">
          {BAND_LABELS.map((label, idx) => (
            <div key={label} className="flex items-center gap-3">
              <span className="text-xs font-mono-num text-[var(--text-muted)] w-12">{label}</span>
              <input
                type="range"
                min={-12}
                max={12}
                step={1}
                value={eq.bands[idx]}
                onChange={(e) => handleBandChange(idx, Number(e.target.value))}
                className="flex-1 accent-[var(--accent-primary)] cursor-pointer"
              />
              <span className="text-xs font-mono-num text-[var(--text-primary)] w-10 text-right">
                {eq.bands[idx] > 0 ? `+${eq.bands[idx]}` : eq.bands[idx]} dB
              </span>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};
