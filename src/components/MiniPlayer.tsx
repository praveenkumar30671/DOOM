import React from 'react';
import { Film, Music, Pause, Play, SkipForward, X } from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { getItemThumbSrc } from '../utils/sorting';

export const MiniPlayer: React.FC = () => {
  const {
    activeMedia,
    viewerOpen,
    isPlaying,
    reopenFromMiniPlayer,
    togglePlayPause,
    nextTrack,
    stopAndClearPlayback,
  } = useEdith();

  if (
    viewerOpen ||
    !activeMedia ||
    (activeMedia.mediaType !== 'video' && activeMedia.mediaType !== 'audio')
  ) {
    return null;
  }

  const thumbSrc = getItemThumbSrc(activeMedia);

  return (
    <div className="fixed bottom-3 left-2 right-2 z-40 max-w-xl mx-auto">
      <div className="flex items-center gap-3 p-2 rounded-2xl bg-[var(--bg-surface)]/95 backdrop-blur-md border border-[var(--border-subtle)] shadow-xl">
        <button
          type="button"
          onClick={reopenFromMiniPlayer}
          className="flex items-center gap-3 min-w-0 flex-1 text-left"
        >
          <div className="w-11 h-11 rounded-xl overflow-hidden bg-[var(--bg-elevated)] shrink-0 flex items-center justify-center">
            {thumbSrc ? (
              <img
                src={thumbSrc}
                alt={activeMedia.name}
                referrerPolicy="no-referrer"
                className="w-full h-full object-cover"
              />
            ) : activeMedia.mediaType === 'video' ? (
              <Film className="w-5 h-5 text-[var(--accent-primary)]" />
            ) : (
              <Music className="w-5 h-5 text-[var(--accent-primary)]" />
            )}
          </div>
          <div className="min-w-0 flex-1">
            <p className="text-xs font-semibold text-[var(--text-primary)] truncate">
              {activeMedia.name}
            </p>
            <p className="text-[11px] text-[var(--text-muted)] truncate">
              {activeMedia.mediaType === 'video' ? 'Video' : activeMedia.artist || 'Audio'} ·{' '}
              {activeMedia.folderName}
            </p>
          </div>
        </button>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={togglePlayPause}
            aria-label={isPlaying ? 'Pause' : 'Play'}
            className="min-w-[40px] min-h-[40px] rounded-xl bg-[var(--accent-primary)] text-[var(--accent-contrast)] flex items-center justify-center"
          >
            {isPlaying ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4 fill-current" />}
          </button>
          <button
            type="button"
            onClick={() => nextTrack(false)}
            aria-label="Next"
            className="min-w-[38px] min-h-[38px] rounded-xl text-[var(--text-secondary)] hover:bg-[var(--bg-elevated)] flex items-center justify-center"
          >
            <SkipForward className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={stopAndClearPlayback}
            aria-label="Close mini player"
            className="min-w-[36px] min-h-[36px] rounded-xl text-[var(--text-muted)] hover:bg-[var(--bg-elevated)] flex items-center justify-center"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      </div>
    </div>
  );
};
