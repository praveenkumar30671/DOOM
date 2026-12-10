import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  ArrowLeft,
  Bookmark,
  Captions,
  Clock,
  FastForward,
  Heart,
  Image as ImageIcon,
  Info,
  Lock,
  Maximize2,
  Music,
  Pause,
  PictureInPicture2,
  Play,
  Repeat,
  Repeat1,
  RotateCcw,
  RotateCw,
  Search,
  Settings,
  Share2,
  Shuffle,
  SkipBack,
  SkipForward,
  Sliders,
  Sun,
  Trash2,
  Unlock,
  Volume2,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import { useEdith } from '../context/EdithContext';
import { buildNativeMediaStreamUrl, isNativeAndroid } from '../native/edithBridge';
import { AspectRatioMode } from '../types/media';
import { formatBytes, formatDuration, getRemainingTrashDays } from '../utils/sorting';
import { DocumentCodeContent } from './DocumentCodeContent';

interface SubtitleCue {
  startMs: number;
  endMs: number;
  text: string;
}

function parseSrtOrVtt(raw: string): SubtitleCue[] {
  const cues: SubtitleCue[] = [];
  const blocks = raw.replace(/\r/g, '').split(/\n\n+/);
  const toMs = (stamp: string) => {
    const clean = stamp.trim().replace(',', '.');
    const parts = clean.split(':');
    if (parts.length === 3) {
      return (Number(parts[0]) * 3600 + Number(parts[1]) * 60 + Number(parts[2])) * 1000;
    }
    if (parts.length === 2) {
      return (Number(parts[0]) * 60 + Number(parts[1])) * 1000;
    }
    return 0;
  };
  for (const blk of blocks) {
    const lines = blk.split('\n').filter(Boolean);
    const arrowIdx = lines.findIndex((l) => l.includes('-->'));
    if (arrowIdx === -1) continue;
    const [s, e] = lines[arrowIdx].split('-->');
    const text = lines.slice(arrowIdx + 1).join('\n').replace(/<[^>]+>/g, '').trim();
    if (text) {
      cues.push({ startMs: toMs(s), endMs: toMs(e), text });
    }
  }
  return cues;
}

export const MediaPlayerModal: React.FC = () => {
  const {
    activeMedia,
    playbackQueue,
    queueIndex,
    viewerOpen,
    isPlaying,
    playbackTimeMs,
    playbackDurationMs,
    volume,
    brightness,
    settings,
    bookmarks,
    sleepTimerEndsAt,
    backgroundSeekRequest,
    playerInfoOpen,
    setPlayerInfoOpen,
    playerQuickPanelOpen,
    setPlayerQuickPanelOpen,
    setSettingsOpen,
    resolveMediaUrl,
    getCachedUrl,
    closePlayerToMini,
    togglePlayPause,
    nextTrack,
    prevTrack,
    jumpToQueueIndex,
    seekAudioToMs,
    setVolume,
    setBrightness,
    setPlaybackProgress,
    savePosition,
    updateSettings,
    toggleFavorite,
    moveToTrash,
    restoreFromTrash,
    deletePermanently,
    moveToVault,
    renameItem,
    addBookmark,
    removeBookmark,
    setSleepTimerMinutes,
    setEqualizerOpen,
    shareMediaItems,
    setAsWallpaper,
    triggerPipMode,
    showToast,
  } = useEdith();

  const [mediaUrl, setMediaUrl] = useState<string | null>(null);
  const [videoReady, setVideoReady] = useState(false);
  const [floatControlsVisible, setFloatControlsVisible] = useState(true);
  const [controlsLocked, setControlsLocked] = useState(false);
  const [speed2xActive, setSpeed2xActive] = useState(false);
  const [seekBadge, setSeekBadge] = useState<string | null>(null);
  const [resumePromptMs, setResumePromptMs] = useState<number | null>(null);
  const [docSearchOpen, setDocSearchOpen] = useState(false);
  const [activeGestureHud, setActiveGestureHud] = useState<{
    kind: 'brightness' | 'volume';
    pct: number;
  } | null>(null);

  // Image viewer zoom / pan / rotate / slideshow
  const [zoom, setZoom] = useState(1);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const [rotation, setRotation] = useState(0);
  const [slideshowOn, setSlideshowOn] = useState(false);
  const [confirmDeleteOpen, setConfirmDeleteOpen] = useState(false);
  const [sleepMenuOpen, setSleepMenuOpen] = useState(false);

  // Subtitles
  const [subtitles, setSubtitles] = useState<SubtitleCue[]>([]);
  const subtitleInputRef = useRef<HTMLInputElement | null>(null);

  const [renaming, setRenaming] = useState(false);
  const [renameText, setRenameText] = useState('');
  const [bookmarkLabel, setBookmarkLabel] = useState('');

  // Track viewport orientation cleanly for invisible gesture edge placement
  const [isLandscapeViewport, setIsLandscapeViewport] = useState(() =>
    typeof window !== 'undefined' ? window.innerWidth > window.innerHeight : false
  );

  const videoRef = useRef<HTMLVideoElement | null>(null);
  const autoHideRef = useRef<number | null>(null);
  const longPressRef = useRef<number | null>(null);
  const lastTapRef = useRef<{ time: number; x: number; y: number } | null>(null);
  const touchStartRef = useRef<{ x: number; y: number; fromBottomEdge: boolean } | null>(null);
  const pinchZoomRef = useRef<{ startDist: number; startZoom: number } | null>(null);
  const panStartRef = useRef<{ x: number; y: number; origX: number; origY: number } | null>(null);
  const gestureStartRef = useRef<{
    kind: 'brightness' | 'volume';
    axis: 'x' | 'y';
    startCoord: number;
    startValue: number;
  } | null>(null);

  useEffect(() => {
    const onResize = () => {
      setIsLandscapeViewport(window.innerWidth > window.innerHeight);
    };
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  // 4-second auto-hide trigger for Float Setting Bar; pause hiding while dialogs/search/menus are active
  const interactionLockedOpen =
    docSearchOpen || playerQuickPanelOpen || playerInfoOpen || confirmDeleteOpen;

  const triggerFloatBar4s = useCallback(() => {
    setFloatControlsVisible(true);
    if (autoHideRef.current) window.clearTimeout(autoHideRef.current);
    if (interactionLockedOpen) return;
    autoHideRef.current = window.setTimeout(() => {
      setFloatControlsVisible(false);
    }, 4000);
  }, [interactionLockedOpen]);

  useEffect(() => {
    if (interactionLockedOpen) {
      if (autoHideRef.current) window.clearTimeout(autoHideRef.current);
      setFloatControlsVisible(true);
    }
  }, [interactionLockedOpen]);

  useEffect(() => {
    if (!activeMedia) {
      setMediaUrl(null);
      return;
    }
    setZoom(1);
    setPan({ x: 0, y: 0 });
    setRotation(0);
    setVideoReady(false);
    setControlsLocked(false);
    setConfirmDeleteOpen(false);
    setSleepMenuOpen(false);
    setDocSearchOpen(false);
    setSubtitles([]);
    triggerFloatBar4s();

    if (
      activeMedia.mediaType === 'video' &&
      settings.resumeBehavior === 'ask' &&
      activeMedia.lastPositionMs > 2000
    ) {
      setResumePromptMs(activeMedia.lastPositionMs);
    } else {
      setResumePromptMs(null);
    }

    const cached = getCachedUrl(activeMedia.id);
    setMediaUrl(cached || null);
    let cancelled = false;
    resolveMediaUrl(activeMedia).then((url) => {
      if (!cancelled) setMediaUrl(url || null);
    });
    return () => {
      cancelled = true;
    };
  }, [activeMedia?.id, getCachedUrl, resolveMediaUrl, settings.resumeBehavior, triggerFloatBar4s]);

  // Image Slideshow Auto-Advance
  useEffect(() => {
    if (!slideshowOn || !viewerOpen || activeMedia?.mediaType !== 'image') return;
    const id = window.setInterval(() => {
      nextTrack();
    }, 3200);
    return () => window.clearInterval(id);
  }, [slideshowOn, viewerOpen, activeMedia?.mediaType, nextTrack]);

  // Sync video volume & playback rate (works both fullscreen & minimized in MiniPlayer)
  useEffect(() => {
    const vid = videoRef.current;
    if (!vid || !activeMedia || activeMedia.mediaType !== 'video') return;
    vid.volume = volume;
    vid.playbackRate = speed2xActive ? 2.0 : settings.playbackSpeed;
  }, [volume, settings.playbackSpeed, speed2xActive, activeMedia?.id, activeMedia?.mediaType]);

  useEffect(() => {
    const vid = videoRef.current;
    if (!vid || !activeMedia || activeMedia.mediaType !== 'video') return;
    if (isPlaying) {
      vid.play().catch(() => {});
    } else {
      vid.pause();
    }
  }, [isPlaying, mediaUrl, activeMedia?.id, activeMedia?.mediaType]);

  // Resume WebView video cleanly from Media3 lock-screen position upon unlocking device
  useEffect(() => {
    if (!backgroundSeekRequest || !activeMedia || activeMedia.mediaType !== 'video') return;
    if (backgroundSeekRequest.id !== activeMedia.id) return;
    const vid = videoRef.current;
    if (!vid) return;
    const targetSec = Math.max(0, backgroundSeekRequest.positionMs / 1000);
    if (Math.abs(vid.currentTime - targetSec) > 0.35) {
      vid.currentTime = targetSec;
    }
    if (isPlaying) {
      vid.play().catch(() => {});
    } else {
      vid.pause();
    }
  }, [backgroundSeekRequest, activeMedia, isPlaying]);

  const handleVideoLoadedMetadata = () => {
    const vid = videoRef.current;
    if (!vid || !activeMedia) return;
    const durMs = Math.round((vid.duration || 0) * 1000);
    const resumeTarget =
      settings.resumeBehavior === 'resume' &&
      activeMedia.lastPositionMs > 500 &&
      activeMedia.lastPositionMs < durMs - 1000
        ? activeMedia.lastPositionMs
        : 0;
    setPlaybackProgress(resumeTarget, durMs);
    if (resumeTarget > 0) {
      vid.currentTime = resumeTarget / 1000;
    }
    if (isPlaying) {
      vid.play().catch(() => {});
    }
  };

  if (!activeMedia) return null;
  if (!viewerOpen && activeMedia.mediaType !== 'video') return null;

  const isVideo = activeMedia.mediaType === 'video';
  const posterThumb = activeMedia.thumbFileUri || activeMedia.thumbnailDataUrl;

  // Keep minimized video mounted offscreen so MiniPlayer multitasking plays smoothly
  if (!viewerOpen && isVideo) {
    return (
      <div
        aria-hidden="true"
        className="fixed -left-[9999px] top-0 w-px h-px opacity-0 pointer-events-none overflow-hidden"
      >
        {mediaUrl && (
          <video
            key={activeMedia.id}
            ref={videoRef}
            src={mediaUrl}
            playsInline
            preload="auto"
            onLoadedMetadata={handleVideoLoadedMetadata}
            onLoadedData={() => setVideoReady(true)}
            onTimeUpdate={(e) => {
              const el = e.currentTarget;
              const ms = Math.round(el.currentTime * 1000);
              const dur = Math.round((el.duration || 0) * 1000);
              setPlaybackProgress(ms, dur);
              if (ms > 0 && ms % 2000 < 300) {
                savePosition(activeMedia.id, ms);
              }
            }}
            onEnded={() => nextTrack(true)}
          />
        )}
      </div>
    );
  }
  const isImage = activeMedia.mediaType === 'image';
  const isAudio = activeMedia.mediaType === 'audio';
  const isDocOrCode = activeMedia.mediaType === 'document' || activeMedia.mediaType === 'code';
  const isApkOrArchive = activeMedia.mediaType === 'apk' || activeMedia.mediaType === 'archive';
  const isTrashed = activeMedia.isTrashed;
  const itemBookmarks = bookmarks.filter((b) => b.mediaId === activeMedia.id);

  // Invisible gesture layout depends on scroll mode / orientation
  const useEdgeVerticalSliders =
    settings.playerNavMode === 'horizontal' ||
    settings.orientationPreference === 'landscape' ||
    isLandscapeViewport;

  const activeSubtitleText =
    subtitles.find((s) => playbackTimeMs >= s.startMs && playbackTimeMs <= s.endMs)?.text || null;

  const handleVideoSeekMs = (ms: number) => {
    const vid = videoRef.current;
    if (!vid) return;
    const clamped = Math.max(0, Math.min(ms, (vid.duration || 0) * 1000));
    vid.currentTime = clamped / 1000;
    setPlaybackProgress(clamped, Math.round((vid.duration || 0) * 1000));
    savePosition(activeMedia.id, clamped);
  };

  const handleInvisibleSliderStart = (
    kind: 'brightness' | 'volume',
    axis: 'x' | 'y',
    e: React.PointerEvent<HTMLDivElement>
  ) => {
    e.stopPropagation();
    e.currentTarget.setPointerCapture(e.pointerId);
    gestureStartRef.current = {
      kind,
      axis,
      startCoord: axis === 'x' ? e.clientX : e.clientY,
      startValue: kind === 'brightness' ? brightness : volume,
    };
    const pct =
      kind === 'brightness'
        ? Math.round(((brightness - 0.2) / 1.2) * 100)
        : Math.round(volume * 100);
    setActiveGestureHud({ kind, pct: Math.max(0, Math.min(100, pct)) });
  };

  const handleInvisibleSliderMove = (e: React.PointerEvent<HTMLDivElement>) => {
    const g = gestureStartRef.current;
    if (!g) return;
    e.stopPropagation();
    const coord = g.axis === 'x' ? e.clientX : e.clientY;
    // Horizontal drag right = up; Vertical drag up = up
    const deltaPx = g.axis === 'x' ? coord - g.startCoord : g.startCoord - coord;
    const span = g.axis === 'x' ? Math.max(180, window.innerWidth * 0.6) : Math.max(180, window.innerHeight * 0.55);
    const ratioDelta = deltaPx / span;

    if (g.kind === 'brightness') {
      const next = Math.max(0.2, Math.min(1.4, g.startValue + ratioDelta * 1.2));
      setBrightness(next);
      const pct = Math.round(((next - 0.2) / 1.2) * 100);
      setActiveGestureHud({ kind: 'brightness', pct: Math.max(0, Math.min(100, pct)) });
    } else {
      const next = Math.max(0, Math.min(1, g.startValue + ratioDelta));
      setVolume(next);
      setActiveGestureHud({ kind: 'volume', pct: Math.round(next * 100) });
    }
  };

  const handleInvisibleSliderEnd = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!gestureStartRef.current) return;
    e.stopPropagation();
    gestureStartRef.current = null;
    setActiveGestureHud(null);
  };

  const handleTouchStart = (e: React.TouchEvent<HTMLDivElement>) => {
    if (isImage && e.touches.length === 2) {
      const dx = e.touches[0].clientX - e.touches[1].clientX;
      const dy = e.touches[0].clientY - e.touches[1].clientY;
      pinchZoomRef.current = { startDist: Math.hypot(dx, dy), startZoom: zoom };
      return;
    }
    if (isImage && zoom > 1 && e.touches.length === 1) {
      panStartRef.current = {
        x: e.touches[0].clientX,
        y: e.touches[0].clientY,
        origX: pan.x,
        origY: pan.y,
      };
    }
  };

  const handleTouchMove = (e: React.TouchEvent<HTMLDivElement>) => {
    if (isImage && e.touches.length === 2 && pinchZoomRef.current) {
      const dx = e.touches[0].clientX - e.touches[1].clientX;
      const dy = e.touches[0].clientY - e.touches[1].clientY;
      const dist = Math.hypot(dx, dy);
      const nextZoom = Math.min(
        4,
        Math.max(1, Number((pinchZoomRef.current.startZoom * (dist / pinchZoomRef.current.startDist)).toFixed(2)))
      );
      setZoom(nextZoom);
      if (nextZoom <= 1.02) setPan({ x: 0, y: 0 });
      return;
    }
    if (isImage && zoom > 1 && e.touches.length === 1 && panStartRef.current) {
      const dx = e.touches[0].clientX - panStartRef.current.x;
      const dy = e.touches[0].clientY - panStartRef.current.y;
      setPan({ x: panStartRef.current.origX + dx, y: panStartRef.current.origY + dy });
    }
  };

  const handleTouchEnd = () => {
    pinchZoomRef.current = null;
    panStartRef.current = null;
  };

  const handleSurfacePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (controlsLocked) return;
    const fromBottomEdge = e.clientY >= window.innerHeight - 36;
    touchStartRef.current = { x: e.clientX, y: e.clientY, fromBottomEdge };

    if (isVideo) {
      longPressRef.current = window.setTimeout(() => {
        if (settings.longPressMode === 'speed2x') {
          setSpeed2xActive(true);
        } else {
          setPlayerQuickPanelOpen(true);
        }
      }, 420);
    }
  };

  const handleSurfacePointerCancel = () => {
    if (longPressRef.current) {
      window.clearTimeout(longPressRef.current);
      longPressRef.current = null;
    }
    if (speed2xActive) setSpeed2xActive(false);
    touchStartRef.current = null;
  };

  const handleSurfacePointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    if (controlsLocked) {
      triggerFloatBar4s();
      return;
    }
    if (longPressRef.current) {
      window.clearTimeout(longPressRef.current);
      longPressRef.current = null;
    }
    if (speed2xActive) {
      setSpeed2xActive(false);
      touchStartRef.current = null;
      return;
    }

    const start = touchStartRef.current;
    touchStartRef.current = null;
    if (!start) return;

    const dx = e.clientX - start.x;
    const dy = e.clientY - start.y;

    if (start.fromBottomEdge && dy < -24) {
      triggerFloatBar4s();
      return;
    }

    if (isImage && zoom > 1.05) {
      return;
    }

    if (Math.abs(dx) > 65 || Math.abs(dy) > 65) {
      if (isVideo && dy > 110 && Math.abs(dy) > Math.abs(dx) && settings.playerNavMode === 'horizontal') {
        closePlayerToMini();
        return;
      }
      if (isVideo && dy < -90 && Math.abs(dy) > Math.abs(dx) && settings.playerNavMode === 'horizontal') {
        setPlayerInfoOpen(true);
        return;
      }

      if (settings.playerNavMode === 'vertical') {
        if (Math.abs(dy) > Math.abs(dx)) {
          if (dy < -65) nextTrack();
          else if (dy > 65) prevTrack();
          return;
        }
      } else {
        if (Math.abs(dx) > Math.abs(dy)) {
          if (dx < -65) nextTrack();
          else if (dx > 65) prevTrack();
          return;
        }
      }
      return;
    }

    // Double-tap detection
    const now = Date.now();
    const lastTap = lastTapRef.current;
    if (lastTap && now - lastTap.time < 260) {
      lastTapRef.current = null;
      if (isVideo) {
        const isLeft = e.clientX < window.innerWidth * 0.45;
        const isRight = e.clientX > window.innerWidth * 0.55;
        if (isLeft) {
          handleVideoSeekMs(playbackTimeMs - 10000);
          setSeekBadge('-10s');
          setTimeout(() => setSeekBadge(null), 650);
          return;
        }
        if (isRight) {
          handleVideoSeekMs(playbackTimeMs + 10000);
          setSeekBadge('+10s');
          setTimeout(() => setSeekBadge(null), 650);
          return;
        }
      } else if (isImage) {
        if (zoom > 1.1) {
          setZoom(1);
          setPan({ x: 0, y: 0 });
        } else {
          setZoom(2.5);
        }
        return;
      }
    }
    lastTapRef.current = { time: now, x: e.clientX, y: e.clientY };

    // Single tap toggles 4-second Floating Setting Bar visibility
    if (floatControlsVisible) {
      if (autoHideRef.current) window.clearTimeout(autoHideRef.current);
      setFloatControlsVisible(false);
    } else {
      triggerFloatBar4s();
    }
  };

  const executeDeleteNow = async () => {
    const id = activeMedia.id;
    const isLast = playbackQueue.length <= 1;
    setConfirmDeleteOpen(false);
    if (isTrashed) {
      await deletePermanently([id]);
    } else {
      await moveToTrash([id]);
    }
    if (isLast) {
      closePlayerToMini();
    } else {
      nextTrack();
    }
  };

  const handleRestoreAction = async () => {
    const id = activeMedia.id;
    const isLast = playbackQueue.length <= 1;
    await restoreFromTrash([id]);
    if (isLast) {
      closePlayerToMini();
    } else {
      nextTrack();
    }
  };

  const aspectClass =
    settings.aspectRatio === 'fill' || settings.aspectRatio === 'crop'
      ? 'object-cover w-full h-full'
      : settings.aspectRatio === 'stretch'
      ? 'object-fill w-full h-full'
      : settings.aspectRatio === '16:9'
      ? 'aspect-video w-full max-h-full object-contain'
      : settings.aspectRatio === '4:3'
      ? 'aspect-[4/3] w-full max-h-full object-contain'
      : 'object-contain max-w-full max-h-full';

  const progressPct =
    playbackDurationMs > 0
      ? Math.min(100, (playbackTimeMs / playbackDurationMs) * 100)
      : 0;

  return (
    <div className="fixed inset-0 z-50 bg-black text-white flex flex-col select-none">
      {/* Hidden Subtitle File Input (.srt / .vtt) */}
      <input
        ref={subtitleInputRef}
        type="file"
        accept=".srt,.vtt,text/vtt"
        className="hidden"
        onChange={async (e) => {
          const f = e.target.files?.[0];
          if (f) {
            const text = await f.text();
            const parsed = parseSrtOrVtt(text);
            setSubtitles(parsed);
            showToast(`Loaded ${parsed.length} subtitle cues`);
          }
          e.target.value = '';
        }}
      />

      {/* MAIN MEDIA CANVAS */}
      <div
        className={`relative flex-1 flex items-center justify-center overflow-hidden ${
          isDocOrCode ? 'touch-auto' : 'touch-none'
        }`}
        style={{ filter: `brightness(${brightness})` }}
        onPointerDown={handleSurfacePointerDown}
        onPointerUp={handleSurfacePointerUp}
        onPointerCancel={handleSurfacePointerCancel}
        onTouchStart={handleTouchStart}
        onTouchMove={handleTouchMove}
        onTouchEnd={handleTouchEnd}
      >
        {isVideo && posterThumb && !videoReady && (
          <img
            src={posterThumb}
            alt=""
            className="absolute inset-0 w-full h-full object-contain pointer-events-none"
          />
        )}

        {isVideo && mediaUrl && (
          <video
            key={activeMedia.id}
            ref={videoRef}
            src={mediaUrl}
            poster={posterThumb}
            playsInline
            autoPlay
            preload="auto"
            onLoadedMetadata={handleVideoLoadedMetadata}
            onLoadedData={() => setVideoReady(true)}
            onError={() => {
              if (isNativeAndroid()) {
                const fallback = buildNativeMediaStreamUrl(
                  activeMedia.filePath || activeMedia.contentUri,
                  activeMedia.mimeType
                );
                if (fallback && mediaUrl !== fallback) {
                  setMediaUrl(fallback);
                }
              }
            }}
            onSeeked={(e) => {
              const el = e.currentTarget;
              const ms = Math.round(el.currentTime * 1000);
              const dur = Math.round((el.duration || 0) * 1000);
              setPlaybackProgress(ms, dur);
            }}
            onTimeUpdate={(e) => {
              const el = e.currentTarget;
              const ms = Math.round(el.currentTime * 1000);
              const dur = Math.round((el.duration || 0) * 1000);
              setPlaybackProgress(ms, dur);
              if (ms > 0 && ms % 2000 < 300) {
                savePosition(activeMedia.id, ms);
              }
            }}
            onEnded={() => nextTrack(true)}
            className={aspectClass}
          />
        )}

        {/* Active Video Subtitles */}
        {isVideo && activeSubtitleText && (
          <div className="absolute bottom-24 left-6 right-6 z-20 text-center pointer-events-none">
            <span className="inline-block px-3 py-1 rounded-lg bg-black/75 text-white text-xs sm:text-sm font-medium leading-snug">
              {activeSubtitleText}
            </span>
          </div>
        )}

        {isImage && (mediaUrl || posterThumb) && (
          <img
            src={mediaUrl || posterThumb || undefined}
            alt={activeMedia.name}
            referrerPolicy="no-referrer"
            draggable={false}
            onError={() => {
              if (isNativeAndroid()) {
                const fallback = buildNativeMediaStreamUrl(
                  activeMedia.filePath || activeMedia.contentUri,
                  activeMedia.mimeType
                );
                if (fallback && mediaUrl !== fallback) {
                  setMediaUrl(fallback);
                }
              }
            }}
            style={{
              transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom}) rotate(${rotation}deg)`,
              transition:
                pinchZoomRef.current || panStartRef.current
                  ? 'none'
                  : 'transform 160ms cubic-bezier(0.16, 1, 0.3, 1)',
            }}
            className="max-w-full max-h-full object-contain"
          />
        )}

        {isAudio && (
          <div className="w-full max-w-md px-6 flex flex-col items-center text-center">
            <div className="w-56 h-56 rounded-3xl overflow-hidden bg-slate-900 border border-white/10 shadow-2xl mb-5 flex items-center justify-center">
              {posterThumb ? (
                <img
                  src={posterThumb}
                  alt={activeMedia.name}
                  referrerPolicy="no-referrer"
                  className="w-full h-full object-cover"
                />
              ) : (
                <Music className="w-16 h-16 text-[var(--accent-primary)]" />
              )}
            </div>
            <h2 className="font-display text-xl font-bold truncate max-w-full">
              {activeMedia.name.replace(/\.[^.]+$/, '')}
            </h2>
            <p className="text-sm text-white/65 mt-1 truncate max-w-full">
              {activeMedia.artist || activeMedia.folderName}
              {activeMedia.album ? ` · ${activeMedia.album}` : ''}
            </p>
          </div>
        )}

        {isDocOrCode && (
          <DocumentCodeContent
            item={activeMedia}
            mediaUrl={mediaUrl}
            searchOpen={docSearchOpen}
            onToggleSearch={setDocSearchOpen}
            onPrevFile={() => prevTrack()}
            onNextFile={() => nextTrack(false)}
          />
        )}

        {isApkOrArchive && (
          <div
            className="w-full max-w-sm mx-auto px-6 py-8 rounded-3xl bg-slate-900/90 border border-white/10 text-center space-y-4"
            onPointerDown={(e) => e.stopPropagation()}
          >
            <div className="w-16 h-16 rounded-2xl mx-auto bg-sky-500/15 text-sky-400 flex items-center justify-center text-xs font-bold uppercase">
              {activeMedia.mediaType}
            </div>
            <div>
              <h2 className="text-base font-bold break-all">{activeMedia.name}</h2>
              <p className="text-xs text-white/60 font-mono-num mt-1">
                {formatBytes(activeMedia.sizeBytes)} · {activeMedia.relativePath}
              </p>
            </div>
            <div className="flex justify-center gap-2 pt-1">
              <button
                type="button"
                onClick={() => shareMediaItems([activeMedia], activeMedia.name)}
                className="px-4 py-2 rounded-xl bg-sky-500 text-slate-950 text-xs font-bold"
              >
                Open / Share With Android
              </button>
              <button
                type="button"
                onClick={() => setPlayerInfoOpen(true)}
                className="px-4 py-2 rounded-xl bg-white/10 text-white text-xs font-semibold"
              >
                Details
              </button>
            </div>
          </div>
        )}

        {/* INVISIBLE BRIGHTNESS & VOLUME TOUCH-DRAG ZONES (Video Player) */}
        {isVideo && !controlsLocked && (
          useEdgeVerticalSliders ? (
            <>
              {/* Horizontal/Landscape Mode: Left-Edge Brightness, Right-Edge Volume */}
              {settings.brightnessGestureEnabled && (
                <div
                  onPointerDown={(e) => handleInvisibleSliderStart('brightness', 'y', e)}
                  onPointerMove={handleInvisibleSliderMove}
                  onPointerUp={handleInvisibleSliderEnd}
                  onPointerCancel={handleInvisibleSliderEnd}
                  aria-label="Brightness drag area"
                  className="absolute left-0 top-24 bottom-20 w-12 z-20 touch-none"
                />
              )}
              {settings.volumeGestureEnabled && (
                <div
                  onPointerDown={(e) => handleInvisibleSliderStart('volume', 'y', e)}
                  onPointerMove={handleInvisibleSliderMove}
                  onPointerUp={handleInvisibleSliderEnd}
                  onPointerCancel={handleInvisibleSliderEnd}
                  aria-label="Volume drag area"
                  className="absolute right-0 top-24 bottom-20 w-12 z-20 touch-none"
                />
              )}
            </>
          ) : (
            <>
              {/* Vertical Scroll Mode (Portrait): Brightness invisible bar below Float Setting Bar; Volume invisible bar above Play/Pause */}
              {settings.brightnessGestureEnabled && (
                <div
                  onPointerDown={(e) => handleInvisibleSliderStart('brightness', 'x', e)}
                  onPointerMove={handleInvisibleSliderMove}
                  onPointerUp={handleInvisibleSliderEnd}
                  onPointerCancel={handleInvisibleSliderEnd}
                  aria-label="Brightness drag bar"
                  className="absolute top-[112px] left-12 right-12 h-9 z-20 touch-none"
                />
              )}
              {settings.volumeGestureEnabled && (
                <div
                  onPointerDown={(e) => handleInvisibleSliderStart('volume', 'x', e)}
                  onPointerMove={handleInvisibleSliderMove}
                  onPointerUp={handleInvisibleSliderEnd}
                  onPointerCancel={handleInvisibleSliderEnd}
                  aria-label="Volume drag bar"
                  className="absolute bottom-[78px] left-12 right-12 h-9 z-20 touch-none"
                />
              )}
            </>
          )
        )}

        {/* Transient Gesture Indicator (only while actively dragging) */}
        {activeGestureHud && (
          <div className="absolute top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 z-40 px-4 py-2 rounded-2xl bg-black/80 border border-white/20 flex items-center gap-2 text-sm font-mono-num font-bold pointer-events-none shadow-xl">
            {activeGestureHud.kind === 'brightness' ? (
              <Sun className="w-4 h-4 text-amber-300" />
            ) : (
              <Volume2 className="w-4 h-4 text-sky-400" />
            )}
            <span>{activeGestureHud.pct}%</span>
          </div>
        )}

        {/* Locked screen indicator */}
        {controlsLocked && floatControlsVisible && (
          <button
            type="button"
            onPointerDown={(e) => e.stopPropagation()}
            onClick={() => setControlsLocked(false)}
            className="absolute top-24 left-1/2 -translate-x-1/2 z-30 px-3.5 py-2 rounded-full bg-black/80 border border-white/25 text-xs font-semibold flex items-center gap-1.5"
          >
            <Unlock className="w-3.5 h-3.5 text-amber-400" />
            <span>Controls Locked · Tap to Unlock</span>
          </button>
        )}

        {/* Resume Ask Prompt */}
        {resumePromptMs !== null && isVideo && (
          <div
            onPointerDown={(e) => e.stopPropagation()}
            className="absolute bottom-24 left-1/2 -translate-x-1/2 z-30 px-3 py-2 rounded-2xl bg-black/85 border border-white/20 flex items-center gap-2 text-xs shadow-xl"
          >
            <button
              type="button"
              onClick={() => {
                handleVideoSeekMs(resumePromptMs);
                setResumePromptMs(null);
              }}
              className="px-2.5 py-1 rounded-lg bg-blue-600 font-semibold"
            >
              Resume {formatDuration(resumePromptMs)}
            </button>
            <button
              type="button"
              onClick={() => {
                handleVideoSeekMs(0);
                setResumePromptMs(null);
              }}
              className="px-2 py-1 rounded-lg bg-white/15"
            >
              Start Over
            </button>
          </div>
        )}

        {speed2xActive && (
          <div className="absolute top-28 left-1/2 -translate-x-1/2 px-3 py-1 rounded-full bg-black/75 border border-white/20 text-xs font-bold flex items-center gap-1.5 pointer-events-none">
            <FastForward className="w-3.5 h-3.5 text-blue-400" />
            <span>2.0x Speed</span>
          </div>
        )}

        {seekBadge && (
          <div className="absolute inset-0 flex items-center justify-center pointer-events-none">
            <div className="px-4 py-2 rounded-2xl bg-black/70 text-lg font-bold font-mono-num">
              {seekBadge}
            </div>
          </div>
        )}
      </div>

      {/* UPPER TOP BAR + DETACHED FLOAT SETTING BAR (4s auto-hide) */}
      {!controlsLocked && (floatControlsVisible || isAudio || isDocOrCode || isApkOrArchive) && (
        <div
          className="absolute top-0 left-0 right-0 z-30 pt-[calc(env(safe-area-inset-top)+0.4rem)] px-3 pointer-events-none"
          onPointerDown={(e) => e.stopPropagation()}
        >
          {/* Upper Top Bar: Left Back + Filename & Size | Right Search (for docs) + Settings Gear */}
          <div className="flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-2xl bg-black/55 backdrop-blur-md border border-white/10 pointer-events-auto">
            <div className="flex items-center gap-2 min-w-0 flex-1">
              <button
                type="button"
                onClick={closePlayerToMini}
                aria-label="Back"
                className="w-9 h-9 rounded-xl hover:bg-white/10 flex items-center justify-center shrink-0"
              >
                <ArrowLeft className="w-5 h-5" />
              </button>
              <div className="min-w-0 flex-1">
                <p className="text-xs font-semibold truncate">{activeMedia.name}</p>
                <p className="text-[10px] font-mono-num text-white/65 truncate">
                  {formatBytes(activeMedia.sizeBytes)} · {queueIndex + 1} / {playbackQueue.length}
                  {isTrashed ? ` · ${getRemainingTrashDays(activeMedia.expiresAtMs)}d left` : ''}
                </p>
              </div>
            </div>

            <div className="flex items-center gap-1 shrink-0">
              {isDocOrCode && (
                <button
                  type="button"
                  onClick={() => setDocSearchOpen((v) => !v)}
                  aria-label="Search in document"
                  className={`w-9 h-9 rounded-xl flex items-center justify-center ${
                    docSearchOpen ? 'bg-sky-500 text-slate-950' : 'hover:bg-white/10 text-white'
                  }`}
                >
                  <Search className="w-4 h-4" />
                </button>
              )}
              <button
                type="button"
                onClick={() => setPlayerQuickPanelOpen(true)}
                aria-label="Viewer settings"
                className="w-9 h-9 rounded-xl hover:bg-white/10 flex items-center justify-center"
              >
                <Settings className="w-4.5 h-4.5" />
              </button>
            </div>
          </div>

          {/* DETACHED FLOAT SETTING BAR (mt-2 so it never touches upper bar; 4s auto-hide on open/swipe/tap) */}
          {floatControlsVisible && (isVideo || isImage || isDocOrCode) && (
            <div className="mt-2 flex justify-center">
              <div className="pointer-events-auto inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-black/45 backdrop-blur-md border border-white/20 shadow-lg">
                <button
                  type="button"
                  onClick={() => {
                    triggerFloatBar4s();
                    toggleFavorite([activeMedia.id]);
                  }}
                  aria-label="Favourite"
                  className="p-2 rounded-full hover:bg-white/10"
                >
                  <Heart
                    className={`w-4 h-4 ${
                      activeMedia.isFavorite ? 'text-rose-500 fill-rose-500' : 'text-white'
                    }`}
                  />
                </button>

                <button
                  type="button"
                  onClick={() => {
                    triggerFloatBar4s();
                    shareMediaItems([activeMedia], activeMedia.name);
                  }}
                  aria-label="Share"
                  className="p-2 rounded-full hover:bg-white/10"
                >
                  <Share2 className="w-4 h-4" />
                </button>

                {!activeMedia.isVaulted && (
                  <button
                    type="button"
                    onClick={async () => {
                      await moveToVault([activeMedia.id]);
                      closePlayerToMini();
                    }}
                    aria-label="Move to Protected"
                    title="Protected"
                    className="p-2 rounded-full hover:bg-white/10"
                  >
                    <Lock className="w-4 h-4" />
                  </button>
                )}

                {isImage && (
                  <button
                    type="button"
                    onClick={() => {
                      triggerFloatBar4s();
                      setAsWallpaper(activeMedia);
                    }}
                    aria-label="Set as wallpaper"
                    className="p-2 rounded-full hover:bg-white/10"
                  >
                    <ImageIcon className="w-4 h-4" />
                  </button>
                )}

                {isTrashed ? (
                  <>
                    <button
                      type="button"
                      onClick={handleRestoreAction}
                      aria-label="Restore"
                      className="px-2.5 py-1 rounded-full bg-emerald-600 text-[11px] font-semibold flex items-center gap-1"
                    >
                      <RotateCcw className="w-3 h-3" />
                      <span>Restore</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => setConfirmDeleteOpen(true)}
                      aria-label="Delete forever"
                      className="p-2 rounded-full text-rose-400 hover:bg-white/10"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </>
                ) : (
                  <button
                    type="button"
                    onClick={() => {
                      if (isImage) setConfirmDeleteOpen(true);
                      else executeDeleteNow();
                    }}
                    aria-label="Delete"
                    className="p-2 rounded-full text-rose-400 hover:bg-white/10"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                )}
              </div>
            </div>
          )}
        </div>
      )}

      {/* VIDEO PLAYER BOTTOM DECK: Centered Play/Pause (NO circle ring, 56x56 invisible hitbox) + Duration + Slim Neon-Blue Timeline */}
      {isVideo && !controlsLocked && (
        <div
          className="absolute bottom-0 left-0 right-0 z-20 pointer-events-none flex flex-col items-center"
          onPointerDown={(e) => e.stopPropagation()}
        >
          {/* Small transparent Play/Pause icon with NO circle border + generous 56x56 invisible hitbox */}
          <button
            type="button"
            onClick={togglePlayPause}
            aria-label={isPlaying ? 'Pause' : 'Play'}
            className="pointer-events-auto min-w-[56px] min-h-[56px] flex items-center justify-center bg-transparent text-white/90 hover:text-white active:scale-90 transition-transform"
          >
            {isPlaying ? (
              <Pause className="w-6 h-6 drop-shadow-[0_2px_6px_rgba(0,0,0,0.85)]" />
            ) : (
              <Play className="w-6 h-6 fill-white/90 drop-shadow-[0_2px_6px_rgba(0,0,0,0.85)]" />
            )}
          </button>

          {/* Timestamp + Quick Lock */}
          <div className="w-full px-3 pb-1 flex items-center justify-between text-[11px] font-mono-num text-white/85 pointer-events-auto">
            <span className="w-8" />
            <span>
              {formatDuration(playbackTimeMs)} / {formatDuration(playbackDurationMs)}
            </span>
            <button
              type="button"
              onClick={() => setControlsLocked(true)}
              aria-label="Lock player screen"
              className="w-8 h-6 flex items-center justify-end text-white/70 hover:text-white"
            >
              <Lock className="w-3.5 h-3.5" />
            </button>
          </div>

          {/* Slim Neon-Blue Timeline Bar */}
          <div className="relative w-full h-4 flex items-end pointer-events-auto pb-0.5">
            <div className="w-full h-[3px] bg-white/20 relative">
              <div
                className="h-full bg-sky-400 shadow-[0_0_8px_#38bdf8] transition-[width] duration-75"
                style={{ width: `${progressPct}%` }}
              />
            </div>
            <input
              type="range"
              min={0}
              max={Math.max(100, playbackDurationMs)}
              value={playbackTimeMs}
              onChange={(e) => handleVideoSeekMs(Number(e.target.value))}
              aria-label="Seek video"
              className="absolute inset-0 w-full h-full opacity-0 cursor-pointer"
            />
          </div>
        </div>
      )}

      {/* IMAGE VIEWER COMPACT ZOOM/ROTATE/SLIDESHOW BAR */}
      {isImage && floatControlsVisible && (
        <div
          className="bg-black/80 backdrop-blur-md border-t border-white/10 px-3 py-2 flex items-center justify-center gap-1.5 z-20"
          onPointerDown={(e) => e.stopPropagation()}
        >
          <button
            type="button"
            onClick={() => {
              triggerFloatBar4s();
              const next = Math.max(1, Number((zoom - 0.5).toFixed(1)));
              setZoom(next);
              if (next === 1) setPan({ x: 0, y: 0 });
            }}
            aria-label="Zoom out"
            className="min-w-[34px] min-h-[34px] rounded-xl bg-white/10 flex items-center justify-center"
          >
            <ZoomOut className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => {
              triggerFloatBar4s();
              setZoom(1);
              setPan({ x: 0, y: 0 });
            }}
            className="text-xs font-mono-num w-10 text-center"
          >
            {zoom}×
          </button>
          <button
            type="button"
            onClick={() => {
              triggerFloatBar4s();
              setZoom((z) => Math.min(4, Number((z + 0.5).toFixed(1))));
            }}
            aria-label="Zoom in"
            className="min-w-[34px] min-h-[34px] rounded-xl bg-white/10 flex items-center justify-center"
          >
            <ZoomIn className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => {
              triggerFloatBar4s();
              setRotation((r) => (r + 90) % 360);
            }}
            aria-label="Rotate image"
            className="min-w-[34px] min-h-[34px] rounded-xl bg-white/10 flex items-center justify-center"
          >
            <RotateCw className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => {
              triggerFloatBar4s();
              setSlideshowOn((s) => !s);
            }}
            className={`px-2.5 h-[34px] rounded-xl text-[11px] font-semibold ${
              slideshowOn ? 'bg-blue-600 text-white' : 'bg-white/10 text-white/80'
            }`}
          >
            {slideshowOn ? 'Stop' : 'Slide'}
          </button>
        </div>
      )}

      {/* AUDIO PLAYER BOTTOM DECK */}
      {isAudio && (
        <div
          className="px-5 pb-7 pt-3 bg-gradient-to-t from-black via-black/90 to-transparent space-y-4 z-20"
          onPointerDown={(e) => e.stopPropagation()}
        >
          <div>
            <input
              type="range"
              min={0}
              max={Math.max(100, playbackDurationMs)}
              value={playbackTimeMs}
              onChange={(e) => seekAudioToMs(Number(e.target.value))}
              className="edith-slider w-full bg-white/25 rounded-full"
            />
            <div className="flex justify-between text-xs font-mono-num text-white/60 mt-1">
              <span>{formatDuration(playbackTimeMs)}</span>
              <span>{formatDuration(playbackDurationMs)}</span>
            </div>
          </div>

          <div className="flex items-center justify-between max-w-xs mx-auto">
            <button
              type="button"
              onClick={() => updateSettings({ shuffleEnabled: !settings.shuffleEnabled })}
              aria-label="Shuffle"
              className={`w-10 h-10 rounded-full flex items-center justify-center ${
                settings.shuffleEnabled ? 'bg-blue-600 text-white' : 'bg-white/10 text-white/70'
              }`}
            >
              <Shuffle className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={prevTrack}
              aria-label="Previous track"
              className="w-11 h-11 rounded-full bg-white/10 flex items-center justify-center"
            >
              <SkipBack className="w-5 h-5" />
            </button>
            <button
              type="button"
              onClick={togglePlayPause}
              aria-label={isPlaying ? 'Pause' : 'Play'}
              className="w-14 h-14 rounded-full bg-blue-600 flex items-center justify-center shadow-lg"
            >
              {isPlaying ? <Pause className="w-6 h-6" /> : <Play className="w-6 h-6 fill-white" />}
            </button>
            <button
              type="button"
              onClick={() => nextTrack(false)}
              aria-label="Next track"
              className="w-11 h-11 rounded-full bg-white/10 flex items-center justify-center"
            >
              <SkipForward className="w-5 h-5" />
            </button>
            <button
              type="button"
              onClick={() => {
                const order = ['off', 'all', 'one'] as const;
                const next = order[(order.indexOf(settings.repeatMode) + 1) % order.length];
                updateSettings({ repeatMode: next });
              }}
              aria-label="Repeat mode"
              className={`w-10 h-10 rounded-full flex items-center justify-center ${
                settings.repeatMode !== 'off' ? 'bg-blue-600 text-white' : 'bg-white/10 text-white/70'
              }`}
            >
              {settings.repeatMode === 'one' ? (
                <Repeat1 className="w-4 h-4" />
              ) : (
                <Repeat className="w-4 h-4" />
              )}
            </button>
          </div>

          <div className="flex items-center justify-between gap-2 pt-1 relative">
            <button
              type="button"
              onClick={() => setEqualizerOpen(true)}
              className="px-3 py-2 rounded-xl bg-white/10 text-xs font-semibold flex items-center gap-1.5"
            >
              <Sliders className="w-3.5 h-3.5" />
              <span>Equalizer</span>
            </button>
            <button
              type="button"
              onClick={() => {
                const speeds = [0.75, 1, 1.25, 1.5, 2];
                const next =
                  speeds[(speeds.indexOf(settings.audioPlaybackSpeed) + 1) % speeds.length];
                updateSettings({ audioPlaybackSpeed: next });
              }}
              className="px-3 py-2 rounded-xl bg-white/10 text-xs font-mono-num font-semibold"
            >
              {settings.audioPlaybackSpeed}×
            </button>
            <button
              type="button"
              onClick={() => setSleepMenuOpen((v) => !v)}
              className={`px-3 py-2 rounded-xl text-xs font-semibold flex items-center gap-1.5 ${
                sleepTimerEndsAt ? 'bg-blue-600 text-white' : 'bg-white/10 text-white'
              }`}
            >
              <Clock className="w-3.5 h-3.5" />
              <span>{sleepTimerEndsAt ? 'Timer On' : 'Sleep'}</span>
            </button>

            {sleepMenuOpen && (
              <div className="absolute bottom-12 right-0 p-2 rounded-2xl bg-[var(--bg-surface)] text-[var(--text-primary)] border border-[var(--border-subtle)] shadow-2xl flex flex-wrap gap-1.5 max-w-[230px]">
                {[null, 10, 15, 30, 45, 60].map((m) => (
                  <button
                    key={String(m)}
                    type="button"
                    onClick={() => {
                      setSleepTimerMinutes(m);
                      setSleepMenuOpen(false);
                    }}
                    className="px-2.5 py-1.5 rounded-lg bg-[var(--bg-elevated)] text-xs font-semibold"
                  >
                    {m === null ? 'Off' : `${m}m`}
                  </button>
                ))}
              </div>
            )}
          </div>
        </div>
      )}

      {/* Single Confirmation Dialog for Delete */}
      {confirmDeleteOpen && (
        <div
          className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-end sm:items-center justify-center p-4"
          onClick={() => setConfirmDeleteOpen(false)}
        >
          <div
            className="w-full max-w-sm rounded-2xl bg-[var(--bg-surface)] text-[var(--text-primary)] border border-[var(--border-subtle)] p-5"
            onClick={(e) => e.stopPropagation()}
          >
            <h3 className="text-base font-bold">
              {isTrashed ? 'Delete Forever?' : 'Move to Recently Deleted?'}
            </h3>
            <p className="mt-1.5 text-xs text-[var(--text-secondary)]">
              {isTrashed
                ? `"${activeMedia.name}" will be permanently deleted.`
                : `"${activeMedia.name}" will be kept in Recently Deleted for 30 days.`}
            </p>
            <div className="mt-4 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmDeleteOpen(false)}
                className="px-4 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs font-medium"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={executeDeleteNow}
                className="px-4 py-2 rounded-xl bg-rose-600 text-white text-xs font-semibold"
              >
                {isTrashed ? 'Delete Forever' : 'Move to Trash'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* VIDEO & VIEWER SETTINGS SHEET (Gear Icon) */}
      {playerQuickPanelOpen && (
        <div
          className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-end justify-center"
          onClick={() => setPlayerQuickPanelOpen(false)}
        >
          <div
            className="w-full max-w-md max-h-[84vh] overflow-y-auto rounded-t-3xl bg-[var(--bg-surface)] text-[var(--text-primary)] p-5 space-y-4 border-t border-[var(--border-subtle)]"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h3 className="font-display text-base font-bold truncate pr-2">{activeMedia.name}</h3>
              <button type="button" onClick={() => setPlayerQuickPanelOpen(false)} className="p-1 shrink-0">
                <X className="w-5 h-5" />
              </button>
            </div>

            {isVideo && (
              <>
                <div>
                  <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Playback Speed</p>
                  <div className="flex flex-wrap gap-1.5">
                    {[0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2, 2.5, 3].map((spd) => (
                      <button
                        key={spd}
                        type="button"
                        onClick={() => updateSettings({ playbackSpeed: spd })}
                        className={`px-2.5 py-1.5 rounded-lg text-xs font-mono-num font-semibold ${
                          settings.playbackSpeed === spd
                            ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                            : 'bg-[var(--bg-elevated)]'
                        }`}
                      >
                        {spd}×
                      </button>
                    ))}
                  </div>
                </div>

                <div>
                  <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Aspect Ratio</p>
                  <div className="flex flex-wrap gap-1.5">
                    {(
                      [
                        ['fit', 'Fit to screen'],
                        ['fill', 'Fill screen'],
                        ['stretch', 'Stretch'],
                        ['original', 'Original ratio'],
                        ['crop', 'Crop'],
                        ['16:9', '16:9'],
                        ['4:3', '4:3'],
                      ] as [AspectRatioMode, string][]
                    ).map(([ar, label]) => (
                      <button
                        key={ar}
                        type="button"
                        onClick={() => updateSettings({ aspectRatio: ar })}
                        className={`px-2.5 py-1.5 rounded-lg text-xs font-semibold ${
                          settings.aspectRatio === ar
                            ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                            : 'bg-[var(--bg-elevated)]'
                        }`}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                </div>

                <div>
                  <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">
                    Swipe Direction & Playback Mode
                  </p>
                  <div className="flex flex-wrap gap-1.5">
                    <button
                      type="button"
                      onClick={() => updateSettings({ playerNavMode: 'vertical' })}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold ${
                        settings.playerNavMode === 'vertical'
                          ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                          : 'bg-[var(--bg-elevated)]'
                      }`}
                    >
                      Swipe: Vertical
                    </button>
                    <button
                      type="button"
                      onClick={() => updateSettings({ playerNavMode: 'horizontal' })}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold ${
                        settings.playerNavMode === 'horizontal'
                          ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                          : 'bg-[var(--bg-elevated)]'
                      }`}
                    >
                      Swipe: Horizontal
                    </button>
                    <button
                      type="button"
                      onClick={() => updateSettings({ repeatMode: 'one' })}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold ${
                        settings.repeatMode === 'one'
                          ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                          : 'bg-[var(--bg-elevated)]'
                      }`}
                    >
                      Repeat current
                    </button>
                    <button
                      type="button"
                      onClick={() => updateSettings({ repeatMode: 'all' })}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold ${
                        settings.repeatMode === 'all'
                          ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                          : 'bg-[var(--bg-elevated)]'
                      }`}
                    >
                      Repeat all
                    </button>
                    <button
                      type="button"
                      onClick={() => updateSettings({ repeatMode: 'off', autoPlayNext: false })}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold ${
                        settings.repeatMode === 'off' && !settings.autoPlayNext
                          ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                          : 'bg-[var(--bg-elevated)]'
                      }`}
                    >
                      Play once
                    </button>
                    <button
                      type="button"
                      onClick={() => updateSettings({ shuffleEnabled: !settings.shuffleEnabled })}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold flex items-center gap-1 ${
                        settings.shuffleEnabled
                          ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                          : 'bg-[var(--bg-elevated)]'
                      }`}
                    >
                      <Shuffle className="w-3.5 h-3.5" />
                      <span>Shuffle</span>
                    </button>
                  </div>
                </div>

                <div>
                  <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Orientation</p>
                  <div className="grid grid-cols-3 gap-2">
                    {(
                      [
                        ['auto', 'Auto / Sensor'],
                        ['portrait', 'Portrait'],
                        ['landscape', 'Landscape'],
                      ] as const
                    ).map(([mode, label]) => (
                      <button
                        key={mode}
                        type="button"
                        onClick={() => updateSettings({ orientationPreference: mode })}
                        className={`py-2 px-2 rounded-xl text-xs font-semibold ${
                          settings.orientationPreference === mode
                            ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                            : 'bg-[var(--bg-elevated)]'
                        }`}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                </div>

                <div>
                  <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Subtitles</p>
                  <button
                    type="button"
                    onClick={() => subtitleInputRef.current?.click()}
                    className="px-3.5 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center gap-1.5"
                  >
                    <Captions className="w-4 h-4 text-sky-400" />
                    <span>Load .srt / .vtt</span>
                  </button>
                </div>

                <div>
                  <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">Sleep Timer</p>
                  <div className="flex flex-wrap gap-1.5">
                    {[null, 10, 15, 30, 60].map((m) => (
                      <button
                        key={String(m)}
                        type="button"
                        onClick={() => setSleepTimerMinutes(m)}
                        className={`px-3 py-1.5 rounded-lg text-xs font-semibold ${
                          (m === null && !sleepTimerEndsAt)
                            ? 'bg-[var(--accent-primary)] text-[var(--accent-contrast)]'
                            : 'bg-[var(--bg-elevated)]'
                        }`}
                      >
                        {m === null ? 'Off' : `${m}m`}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="flex items-center justify-between pt-1">
                  <div>
                    <p className="text-sm font-medium">Continue video audio while locked</p>
                    <p className="text-xs text-[var(--text-muted)]">Keep audio playing on screen lock</p>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      updateSettings({ continueVideoAudioLocked: !settings.continueVideoAudioLocked })
                    }
                    className={`w-12 h-7 rounded-full p-1 transition-colors ${
                      settings.continueVideoAudioLocked ? 'bg-emerald-500' : 'bg-slate-600'
                    }`}
                  >
                    <div
                      className={`w-5 h-5 rounded-full bg-white transition-transform ${
                        settings.continueVideoAudioLocked ? 'translate-x-5' : 'translate-x-0'
                      }`}
                    />
                  </button>
                </div>
              </>
            )}

            {/* Quick Utility Buttons */}
            <div className="flex flex-wrap gap-2 pt-2 border-t border-[var(--border-subtle)]">
              {isVideo && (
                <button
                  type="button"
                  onClick={() => {
                    setPlayerQuickPanelOpen(false);
                    triggerPipMode();
                  }}
                  className="px-3 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center gap-1.5"
                >
                  <PictureInPicture2 className="w-3.5 h-3.5 text-sky-400" />
                  <span>PiP</span>
                </button>
              )}
              <button
                type="button"
                onClick={() => {
                  setPlayerQuickPanelOpen(false);
                  setPlayerInfoOpen(true);
                }}
                className="px-3 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center gap-1.5"
              >
                <Info className="w-3.5 h-3.5 text-sky-400" />
                <span>Info</span>
              </button>
              <button
                type="button"
                onClick={() => {
                  setPlayerQuickPanelOpen(false);
                  setSettingsOpen(true);
                }}
                className="px-3 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center gap-1.5"
              >
                <Settings className="w-3.5 h-3.5 text-sky-400" />
                <span>App Settings</span>
              </button>
            </div>
          </div>
        </div>
      )}

      {/* TECHNICAL INFO, EXIF, BOOKMARKS & QUEUE SHEET */}
      {playerInfoOpen && (
        <div
          className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-end justify-center"
          onClick={() => setPlayerInfoOpen(false)}
        >
          <div
            className="w-full max-w-md max-h-[82vh] overflow-y-auto rounded-t-3xl bg-[var(--bg-surface)] text-[var(--text-primary)] p-5 space-y-4 border-t border-[var(--border-subtle)]"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h3 className="font-display text-base font-bold">File Details</h3>
              <button type="button" onClick={() => setPlayerInfoOpen(false)} className="p-1">
                <X className="w-5 h-5" />
              </button>
            </div>

            <div className="space-y-2 text-xs">
              <div className="flex justify-between py-1.5 border-b border-[var(--border-subtle)]">
                <span className="text-[var(--text-muted)]">Filename</span>
                <span className="font-medium truncate max-w-[60%]">{activeMedia.name}</span>
              </div>
              <div className="flex justify-between py-1.5 border-b border-[var(--border-subtle)]">
                <span className="text-[var(--text-muted)]">Type / MIME</span>
                <span className="font-mono-num">{activeMedia.mimeType}</span>
              </div>
              <div className="flex justify-between py-1.5 border-b border-[var(--border-subtle)]">
                <span className="text-[var(--text-muted)]">Resolution</span>
                <span className="font-mono-num">
                  {activeMedia.width && activeMedia.height
                    ? `${activeMedia.width} × ${activeMedia.height}`
                    : 'Audio / Document'}
                </span>
              </div>
              <div className="flex justify-between py-1.5 border-b border-[var(--border-subtle)]">
                <span className="text-[var(--text-muted)]">Size</span>
                <span className="font-mono-num">{formatBytes(activeMedia.sizeBytes)}</span>
              </div>
              <div className="flex justify-between py-1.5 border-b border-[var(--border-subtle)]">
                <span className="text-[var(--text-muted)]">Path</span>
                <span className="font-mono-num truncate max-w-[60%]">{activeMedia.relativePath}</span>
              </div>
              {activeMedia.exif && (activeMedia.exif.cameraMake || activeMedia.exif.cameraModel) && (
                <div className="flex justify-between py-1.5 border-b border-[var(--border-subtle)]">
                  <span className="text-[var(--text-muted)]">Camera EXIF</span>
                  <span className="font-mono-num">
                    {[activeMedia.exif.cameraMake, activeMedia.exif.cameraModel].filter(Boolean).join(' ')}
                  </span>
                </div>
              )}
              {activeMedia.exif?.dateTaken && (
                <div className="flex justify-between py-1.5 border-b border-[var(--border-subtle)]">
                  <span className="text-[var(--text-muted)]">Date Taken</span>
                  <span className="font-mono-num">{activeMedia.exif.dateTaken}</span>
                </div>
              )}
            </div>

            <div className="flex flex-wrap gap-2">
              {renaming ? (
                <div className="flex w-full gap-2">
                  <input
                    type="text"
                    value={renameText}
                    onChange={(e) => setRenameText(e.target.value)}
                    className="flex-1 px-3 py-2 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-xs"
                  />
                  <button
                    type="button"
                    onClick={async () => {
                      await renameItem(activeMedia.id, renameText);
                      setRenaming(false);
                    }}
                    className="px-3 py-2 rounded-xl bg-blue-600 text-white text-xs font-semibold"
                  >
                    Save
                  </button>
                </div>
              ) : (
                <>
                  <button
                    type="button"
                    onClick={() => {
                      setRenameText(activeMedia.name);
                      setRenaming(true);
                    }}
                    className="px-3 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center gap-1.5"
                  >
                    <Maximize2 className="w-3.5 h-3.5" />
                    <span>Rename</span>
                  </button>
                  {!activeMedia.isVaulted && (
                    <button
                      type="button"
                      onClick={async () => {
                        await moveToVault([activeMedia.id]);
                        setPlayerInfoOpen(false);
                        closePlayerToMini();
                      }}
                      className="px-3 py-2 rounded-xl bg-[var(--bg-elevated)] text-xs font-semibold flex items-center gap-1.5"
                    >
                      <Lock className="w-3.5 h-3.5" />
                      <span>Move to Protected</span>
                    </button>
                  )}
                </>
              )}
            </div>

            {isVideo && (
              <div className="pt-2 border-t border-[var(--border-subtle)] space-y-2">
                <p className="text-xs font-semibold text-[var(--text-muted)]">Bookmarks</p>
                <div className="flex gap-2">
                  <input
                    type="text"
                    value={bookmarkLabel}
                    onChange={(e) => setBookmarkLabel(e.target.value)}
                    placeholder={`Mark at ${formatDuration(playbackTimeMs)}`}
                    className="flex-1 px-3 py-1.5 rounded-xl bg-[var(--bg-elevated)] border border-[var(--border-subtle)] text-xs"
                  />
                  <button
                    type="button"
                    onClick={async () => {
                      await addBookmark(activeMedia.id, playbackTimeMs, bookmarkLabel);
                      setBookmarkLabel('');
                    }}
                    className="px-3 py-1.5 rounded-xl bg-blue-600 text-white text-xs font-semibold flex items-center gap-1"
                  >
                    <Bookmark className="w-3.5 h-3.5" />
                    <span>Add</span>
                  </button>
                </div>
                {itemBookmarks.map((bm) => (
                  <div
                    key={bm.id}
                    className="flex items-center justify-between px-3 py-1.5 rounded-xl bg-[var(--bg-elevated)] text-xs"
                  >
                    <button
                      type="button"
                      onClick={() => {
                        handleVideoSeekMs(bm.positionMs);
                        setPlayerInfoOpen(false);
                      }}
                      className="font-medium text-left flex-1"
                    >
                      <span className="font-mono-num text-blue-400 mr-2">
                        {formatDuration(bm.positionMs)}
                      </span>
                      {bm.label}
                    </button>
                    <button
                      type="button"
                      onClick={() => removeBookmark(bm.id)}
                      className="text-[var(--text-muted)] p-1"
                    >
                      <X className="w-3.5 h-3.5" />
                    </button>
                  </div>
                ))}
              </div>
            )}

            <div className="pt-2 border-t border-[var(--border-subtle)]">
              <p className="text-xs font-semibold text-[var(--text-muted)] mb-2">
                Up Next ({playbackQueue.length})
              </p>
              <div className="space-y-1 max-h-36 overflow-y-auto">
                {playbackQueue.map((q, idx) => (
                  <button
                    key={q.id}
                    type="button"
                    onClick={() => {
                      jumpToQueueIndex(idx);
                      setPlayerInfoOpen(false);
                    }}
                    className={`w-full text-left px-2.5 py-1.5 rounded-lg text-xs truncate ${
                      idx === queueIndex
                        ? 'bg-blue-600/20 text-blue-400 font-semibold'
                        : 'hover:bg-[var(--bg-elevated)]'
                    }`}
                  >
                    {idx + 1}. {q.name}
                  </button>
                ))}
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
