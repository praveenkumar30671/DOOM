import React, { useMemo } from 'react';
import { CopyCheck, Trash2, X } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { MediaItem } from '../types/media';
import { formatBytes } from '../utils/sorting';

export const DuplicatesModal: React.FC = () => {
  const { duplicatesOpen, setDuplicatesOpen, items, moveToTrash, openMediaInPlayer } = useEdith();

  const duplicateGroups = useMemo(() => {
    const map = new Map<string, MediaItem[]>();
    const active = items.filter((m) => !m.isTrashed && !m.isVaulted);
    for (const item of active) {
      const key = item.contentHash || `${item.name.toLowerCase()}::${item.sizeBytes}`;
      const list = map.get(key) || [];
      list.push(item);
      map.set(key, list);
    }
    return Array.from(map.values()).filter((group) => group.length > 1);
  }, [items]);

  if (!duplicatesOpen) return null;

  const extraItems = duplicateGroups.flatMap((g) => g.slice(1));
  const reclaimableBytes = extraItems.reduce((sum, i) => sum + i.sizeBytes, 0);

  return (
    <div
      className="fixed inset-0 z-[60] bg-black/70 backdrop-blur-sm flex items-end sm:items-center justify-center p-4"
      onClick={() => setDuplicatesOpen(false)}
    >
      <div
        className="w-full max-w-lg max-h-[85vh] overflow-y-auto rounded-3xl bg-[var(--bg-surface)] text-[var(--text-primary)] border border-[var(--border-subtle)] p-5 space-y-4"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between">
          <div>
            <h3 className="font-display text-lg font-bold">Duplicate File Detection</h3>
            <p className="text-xs text-[var(--text-muted)] font-mono-num">
              {duplicateGroups.length} duplicate group{duplicateGroups.length === 1 ? '' : 's'} ·{' '}
              {formatBytes(reclaimableBytes)} reclaimable
            </p>
          </div>
          <button
            type="button"
            onClick={() => setDuplicatesOpen(false)}
            className="p-1 text-[var(--text-muted)]"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {duplicateGroups.length === 0 ? (
          <div className="py-10 text-center space-y-2">
            <CopyCheck className="w-10 h-10 text-emerald-400 mx-auto" />
            <p className="text-sm font-medium">No duplicate files found</p>
            <p className="text-xs text-[var(--text-muted)]">
              Files are matched using SHA-256 content hashes.
            </p>
          </div>
        ) : (
          <>
            <button
              type="button"
              onClick={() => moveToTrash(extraItems.map((i) => i.id))}
              className="w-full py-2.5 rounded-xl bg-rose-600 text-white text-xs font-semibold flex items-center justify-center gap-2"
            >
              <Trash2 className="w-4 h-4" />
              <span>Move {extraItems.length} Duplicate Copies to Trash</span>
            </button>

            <div className="space-y-3">
              {duplicateGroups.map((group, gIdx) => (
                <div
                  key={gIdx}
                  className="p-3 rounded-2xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] space-y-2"
                >
                  <div className="flex items-center justify-between text-xs">
                    <span className="font-semibold truncate max-w-[70%]">{group[0].name}</span>
                    <span className="font-mono-num text-[var(--text-muted)]">
                      {group.length} copies · {formatBytes(group[0].sizeBytes)}
                    </span>
                  </div>
                  <div className="space-y-1">
                    {group.map((dup, idx) => (
                      <div
                        key={dup.id}
                        className="flex items-center justify-between text-xs py-1 px-2 rounded-lg bg-[var(--bg-surface)]"
                      >
                        <button
                          type="button"
                          onClick={() => {
                            setDuplicatesOpen(false);
                            openMediaInPlayer(dup, group);
                          }}
                          className="truncate text-left flex-1 mr-2 hover:underline"
                        >
                          {idx === 0 ? 'Keep: ' : 'Copy: '}
                          {dup.relativePath}
                        </button>
                        {idx > 0 && (
                          <button
                            type="button"
                            onClick={() => moveToTrash([dup.id])}
                            className="text-rose-400 font-semibold shrink-0"
                          >
                            Trash
                          </button>
                        )}
                      </div>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          </>
        )}
      </div>
    </div>
  );
};
