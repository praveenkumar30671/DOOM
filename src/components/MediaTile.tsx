import React, { useEffect, useRef } from 'react';
import {
  Archive,
  Check,
  Code2,
  FileText,
  Film,
  Heart,
  Image as ImageIcon,
  Music,
  Package,
} from 'lucide-react';
import { MediaItem } from '../types/media';
import { formatBytes, formatDuration, getRemainingTrashDays } from '../utils/sorting';
import { useItemThumb } from '../utils/thumbStore';
import { useEdith } from '../context/EdithContext';

interface MediaTileProps {
  item: MediaItem;
  variant?: 'tile' | 'list';
  isSelecting: boolean;
  isSelected: boolean;
  onOpen: (item: MediaItem) => void;
  onToggleSelect: (id: string) => void;
  onStartDragSelect?: (id: string) => void;
  onDragEnterSelect?: (id: string) => void;
  showTrashDays?: boolean;
  showFilename?: boolean;
  compact?: boolean;
  sharpCorners?: boolean;
}

const MediaTileInner: React.FC<MediaTileProps> = ({
  item,
  variant = 'tile',
  isSelecting,
  isSelected,
  onOpen,
  onToggleSelect,
  onStartDragSelect,
  onDragEnterSelect,
  showTrashDays = false,
  showFilename = false,
  compact = false,
  sharpCorners = false,
}) => {
  const { requestThumbForItem } = useEdith();
  const rootRef = useRef<HTMLDivElement | null>(null);
  const longPressTimer = useRef<number | null>(null);
  const longPressedRef = useRef(false);

  const thumbSrc = useItemThumb(item);

  useEffect(() => {
    if (thumbSrc) return;
    const el = rootRef.current;
    if (!el || typeof IntersectionObserver === 'undefined') {
      requestThumbForItem(item);
      return;
    }

    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) {
          requestThumbForItem(item);
          observer.disconnect();
        }
      },
      { rootMargin: '280px' }
    );
    observer.observe(el);
    return () => observer.disconnect();
  }, [thumbSrc, item, requestThumbForItem]);

  const handlePointerDown = () => {
    longPressedRef.current = false;
    longPressTimer.current = window.setTimeout(() => {
      longPressedRef.current = true;
      onStartDragSelect?.(item.id);
    }, 320);
  };

  const clearLongPress = () => {
    if (longPressTimer.current) {
      window.clearTimeout(longPressTimer.current);
      longPressTimer.current = null;
    }
  };

  const handleClick = () => {
    if (longPressedRef.current) {
      longPressedRef.current = false;
      return;
    }
    if (isSelecting) {
      onToggleSelect(item.id);
    } else {
      onOpen(item);
    }
  };

  const renderFallbackIcon = (sizeCls = 'w-6 h-6') => {
    if (item.mediaType === 'audio') return <Music className={`${sizeCls} text-[var(--accent-primary)]`} />;
    if (item.mediaType === 'video') return <Film className={`${sizeCls} text-[var(--text-secondary)]`} />;
    if (item.mediaType === 'code') return <Code2 className={`${sizeCls} text-violet-400`} />;
    if (item.mediaType === 'document') return <FileText className={`${sizeCls} text-amber-400`} />;
    if (item.mediaType === 'apk') return <Package className={`${sizeCls} text-emerald-400`} />;
    if (item.mediaType === 'archive') return <Archive className={`${sizeCls} text-cyan-400`} />;
    return <ImageIcon className={`${sizeCls} text-[var(--text-secondary)]`} />;
  };

  if (variant === 'list') {
    return (
      <div
        ref={rootRef}
        role="button"
        tabIndex={0}
        onClick={handleClick}
        onPointerDown={handlePointerDown}
        onPointerUp={clearLongPress}
        onPointerCancel={clearLongPress}
        onPointerEnter={() => onDragEnterSelect?.(item.id)}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            handleClick();
          }
        }}
        className={`flex items-center gap-3 px-3 ${compact ? 'py-2' : 'py-2.5'} rounded-xl border transition-colors cursor-pointer select-none ${
          isSelected
            ? 'border-[var(--accent-primary)] bg-[var(--accent-primary)]/10'
            : 'border-[var(--border-subtle)] bg-[var(--bg-surface)] hover:bg-[var(--bg-elevated)]'
        }`}
      >
        <div className="relative w-13 h-13 rounded-lg overflow-hidden shrink-0 bg-[var(--bg-elevated)] flex items-center justify-center">
          {thumbSrc ? (
            <img
              src={thumbSrc}
              alt={item.name}
              referrerPolicy="no-referrer"
              decoding="async"
              className="w-full h-full object-cover"
              loading="lazy"
            />
          ) : (
            renderFallbackIcon('w-5 h-5')
          )}
          {item.mediaType === 'video' && item.durationMs > 0 && (
            <span className="absolute bottom-1 right-1 px-1 py-0.5 rounded bg-black/75 text-[10px] font-mono-num text-white leading-none">
              {formatDuration(item.durationMs)}
            </span>
          )}
        </div>

        <div className="min-w-0 flex-1">
          <div className="flex items-center gap-1.5">
            <p className="text-sm font-medium text-[var(--text-primary)] truncate">
              {item.name}
            </p>
            {item.isFavorite && (
              <Heart className="w-3.5 h-3.5 text-rose-500 fill-rose-500 shrink-0" />
            )}
          </div>
          <div className="flex items-center gap-1.5 text-xs text-[var(--text-muted)] mt-0.5 font-mono-num">
            <span>
              {item.mediaType === 'video'
                ? 'Video'
                : item.mediaType === 'audio'
                ? item.artist || 'Audio'
                : item.mediaType === 'code'
                ? 'Code'
                : item.mediaType === 'document'
                ? 'Document'
                : item.mediaType === 'apk'
                ? 'APK'
                : item.mediaType === 'archive'
                ? 'Archive'
                : 'Image'}
            </span>
            {item.durationMs > 0 && (
              <>
                <span aria-hidden="true">·</span>
                <span>{formatDuration(item.durationMs)}</span>
              </>
            )}
            <span aria-hidden="true">·</span>
            <span>{formatBytes(item.sizeBytes)}</span>
            {showTrashDays && (
              <>
                <span aria-hidden="true">·</span>
                <span className="text-amber-400">
                  {getRemainingTrashDays(item.expiresAtMs)}d / 30d
                </span>
              </>
            )}
          </div>
        </div>

        {isSelecting && (
          <div
            className={`w-6 h-6 rounded-full border-2 flex items-center justify-center shrink-0 transition-colors ${
              isSelected
                ? 'bg-[var(--accent-primary)] border-[var(--accent-primary)] text-[var(--accent-contrast)]'
                : 'border-[var(--text-muted)]/50 bg-transparent'
            }`}
          >
            {isSelected && <Check className="w-3.5 h-3.5" />}
          </div>
        )}
      </div>
    );
  }

  const cornerCls = sharpCorners ? 'rounded-none' : compact ? 'rounded-lg' : 'rounded-xl';

  return (
    <div ref={rootRef} className="flex flex-col">
      <div
        role="button"
        tabIndex={0}
        onClick={handleClick}
        onPointerDown={handlePointerDown}
        onPointerUp={clearLongPress}
        onPointerCancel={clearLongPress}
        onPointerEnter={() => onDragEnterSelect?.(item.id)}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            handleClick();
          }
        }}
        className={`group relative aspect-square ${cornerCls} overflow-hidden bg-[var(--bg-elevated)] cursor-pointer select-none transition-transform duration-150 ${
          isSelected ? 'ring-2 ring-[var(--accent-primary)] scale-[0.96]' : 'active:scale-[0.98]'
        }`}
      >
        {thumbSrc ? (
          <img
            src={thumbSrc}
            alt={item.name}
            referrerPolicy="no-referrer"
            decoding="async"
            className="w-full h-full object-cover"
            loading="lazy"
          />
        ) : (
          <div className="w-full h-full flex flex-col items-center justify-center p-1.5 text-[var(--text-muted)] bg-[var(--bg-elevated)]">
            <div className="mb-1">{renderFallbackIcon('w-6 h-6')}</div>
            <span className="text-[10px] font-medium truncate max-w-full px-1 text-[var(--text-secondary)]">
              {item.name}
            </span>
          </div>
        )}

        {item.mediaType === 'video' && (
          <span className="absolute bottom-1 right-1 px-1.5 py-0.5 rounded bg-black/75 text-[10px] font-mono-num text-white leading-none">
            {formatDuration(item.durationMs)}
          </span>
        )}

        {item.mediaType === 'audio' && (
          <span className="absolute bottom-1 right-1 px-1.5 py-0.5 rounded bg-black/75 text-[10px] font-mono-num text-white leading-none flex items-center gap-0.5">
            <Music className="w-2.5 h-2.5" />
            {formatDuration(item.durationMs)}
          </span>
        )}

        {showTrashDays && (
          <span className="absolute top-1 left-1 px-1.5 py-0.5 rounded bg-black/80 text-[10px] font-mono-num text-amber-300 leading-none">
            {getRemainingTrashDays(item.expiresAtMs)}d / 30d
          </span>
        )}

        {item.isFavorite && !isSelecting && (
          <span className="absolute top-1 right-1 p-1 rounded-full bg-black/55">
            <Heart className="w-2.5 h-2.5 text-rose-500 fill-rose-500" />
          </span>
        )}

        {isSelecting && (
          <div
            className={`absolute top-1.5 right-1.5 w-5 h-5 rounded-full border-2 flex items-center justify-center transition-colors ${
              isSelected
                ? 'bg-[var(--accent-primary)] border-[var(--accent-primary)] text-[var(--accent-contrast)] shadow'
                : 'border-white/85 bg-black/45'
            }`}
          >
            {isSelected && <Check className="w-3 h-3" />}
          </div>
        )}
      </div>

      {showFilename && (
        <p className="mt-1 px-0.5 text-[11px] text-[var(--text-secondary)] truncate">
          {item.name}
        </p>
      )}
    </div>
  );
};

export const MediaTile = React.memo(MediaTileInner);
