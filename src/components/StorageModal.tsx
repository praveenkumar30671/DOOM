import React, { useMemo } from 'react';
import { HardDrive, X } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { formatBytes } from '../utils/sorting';

export const StorageModal: React.FC = () => {
  const { storageOpen, setStorageOpen, items } = useEdith();

  const stats = useMemo(() => {
    const buckets = [
      { key: 'video', label: 'Videos', color: 'bg-blue-500', count: 0, bytes: 0 },
      { key: 'image', label: 'Images', color: 'bg-emerald-500', count: 0, bytes: 0 },
      { key: 'audio', label: 'Audio', color: 'bg-violet-500', count: 0, bytes: 0 },
      { key: 'document', label: 'Documents', color: 'bg-amber-500', count: 0, bytes: 0 },
      { key: 'code', label: 'Code Files', color: 'bg-cyan-500', count: 0, bytes: 0 },
      { key: 'vault', label: 'Protected Vault', color: 'bg-indigo-500', count: 0, bytes: 0 },
      { key: 'trash', label: 'Recently Deleted', color: 'bg-rose-500', count: 0, bytes: 0 },
    ];

    let totalBytes = 0;
    for (const item of items) {
      totalBytes += item.sizeBytes;
      const targetKey = item.isTrashed
        ? 'trash'
        : item.isVaulted
        ? 'vault'
        : item.mediaType;
      const bucket = buckets.find((b) => b.key === targetKey);
      if (bucket) {
        bucket.count += 1;
        bucket.bytes += item.sizeBytes;
      }
    }
    return { buckets, totalBytes, totalCount: items.length };
  }, [items]);

  if (!storageOpen) return null;

  return (
    <div
      className="fixed inset-0 z-[60] bg-black/70 backdrop-blur-sm flex items-end sm:items-center justify-center p-4"
      onClick={() => setStorageOpen(false)}
    >
      <div
        className="w-full max-w-md rounded-3xl bg-[var(--bg-surface)] text-[var(--text-primary)] border border-[var(--border-subtle)] p-5 space-y-4"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <HardDrive className="w-5 h-5 text-[var(--accent-primary)]" />
            <div>
              <h3 className="font-display text-lg font-bold">Storage Overview</h3>
              <p className="text-xs text-[var(--text-muted)] font-mono-num">
                {stats.totalCount} total files · {formatBytes(stats.totalBytes)}
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => setStorageOpen(false)}
            className="p-1 text-[var(--text-muted)]"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        <div className="h-3 w-full rounded-full overflow-hidden bg-[var(--bg-elevated)] flex">
          {stats.buckets.map((b) => {
            const pct = stats.totalBytes > 0 ? (b.bytes / stats.totalBytes) * 100 : 0;
            if (pct <= 0) return null;
            return (
              <div
                key={b.key}
                className={`${b.color} h-full`}
                style={{ width: `${Math.max(2, pct)}%` }}
                title={`${b.label}: ${formatBytes(b.bytes)}`}
              />
            );
          })}
        </div>

        <div className="space-y-2">
          {stats.buckets.map((b) => (
            <div
              key={b.key}
              className="flex items-center justify-between px-3 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs"
            >
              <div className="flex items-center gap-2.5">
                <span className={`w-2.5 h-2.5 rounded-full ${b.color}`} />
                <span className="font-medium">{b.label}</span>
              </div>
              <span className="font-mono-num text-[var(--text-muted)]">
                {b.count} files · {formatBytes(b.bytes)}
              </span>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};
