import { useEffect, useState } from 'react';
import { MediaItem } from '../types/media';

const thumbCache = new Map<string, string>();
const listenersById = new Map<string, Set<() => void>>();

function notifyId(id: string) {
  const set = listenersById.get(id);
  if (!set) return;
  set.forEach((cb) => cb());
}

export function setThumbOverride(id: string, src: string): void {
  if (!id || !src || thumbCache.get(id) === src) return;
  thumbCache.set(id, src);
  notifyId(id);
}

export function setThumbOverridesBatch(entries: Array<{ id: string; thumbSrc: string }>): void {
  for (const { id, thumbSrc } of entries) {
    if (!id || !thumbSrc || thumbCache.get(id) === thumbSrc) continue;
    thumbCache.set(id, thumbSrc);
    notifyId(id);
  }
}

export function getThumbOverride(id?: string): string | undefined {
  if (!id) return undefined;
  return thumbCache.get(id);
}

export function clearThumbOverrides(): void {
  const ids = Array.from(thumbCache.keys());
  thumbCache.clear();
  ids.forEach(notifyId);
}

export function subscribeItemThumb(id: string, cb: () => void): () => void {
  let set = listenersById.get(id);
  if (!set) {
    set = new Set();
    listenersById.set(id, set);
  }
  set.add(cb);
  return () => {
    const current = listenersById.get(id);
    if (!current) return;
    current.delete(cb);
    if (current.size === 0) listenersById.delete(id);
  };
}

export function resolveBestThumbSrc(item?: MediaItem): string | undefined {
  if (!item) return undefined;
  return (
    thumbCache.get(item.id) ||
    item.thumbnailDataUrl ||
    item.thumbFileUri ||
    (item.sourceKind !== 'native' && item.mediaType === 'image' ? item.objectUrl : undefined)
  );
}

/**
 * Per-tile reactive thumbnail hook so resolving 24 thumbnails from native Kotlin
 * updates ONLY those 24 tiles with zero full-library re-renders.
 */
export function useItemThumb(item?: MediaItem): string | undefined {
  const itemId = item?.id;
  const [, setTick] = useState(0);

  useEffect(() => {
    if (!itemId) return;
    return subscribeItemThumb(itemId, () => setTick((t) => t + 1));
  }, [itemId]);

  return resolveBestThumbSrc(item);
}
