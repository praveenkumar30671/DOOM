import { useEffect, useMemo, useRef, useState } from 'react';

/**
 * Progressive / windowed rendering hook so 10,000+ media tiles or list rows render
 * initial frames instantaneously without losing scroll position when items mutate
 * (e.g. favoriting, saving playback progress, or background scans).
 */
export function useWindowedItems<T>(
  items: T[],
  initialCount = 80,
  step = 100,
  resetKey?: string
) {
  const [limit, setLimit] = useState(initialCount);
  const sentinelRef = useRef<HTMLDivElement | null>(null);
  const prevResetKeyRef = useRef<string | undefined>(resetKey);

  useEffect(() => {
    if (resetKey !== undefined) {
      if (prevResetKeyRef.current !== resetKey) {
        prevResetKeyRef.current = resetKey;
        setLimit(initialCount);
      }
    } else if (items.length === 0) {
      setLimit(initialCount);
    }
  }, [resetKey, initialCount, items.length]);

  useEffect(() => {
    const el = sentinelRef.current;
    if (!el || limit >= items.length) return;

    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) {
          setLimit((prev) => Math.min(items.length, prev + step));
        }
      },
      { rootMargin: '900px' }
    );
    observer.observe(el);
    return () => observer.disconnect();
  }, [limit, items.length, step]);

  const visibleItems = useMemo(() => items.slice(0, limit), [items, limit]);
  const hasMore = limit < items.length;

  const jumpToIndex = (index: number) => {
    if (index >= limit) {
      setLimit(Math.min(items.length, index + step));
    }
  };

  return { visibleItems, hasMore, sentinelRef, jumpToIndex };
}
