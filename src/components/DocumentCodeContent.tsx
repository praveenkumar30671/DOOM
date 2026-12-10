import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  Copy,
  Download,
  Search,
  WrapText,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import { getMediaBlob } from '../db/indexedDb';
import { isNativeAndroid, readNativeFileText, renderNativePdfPage } from '../native/edithBridge';
import { MediaItem } from '../types/media';
import {
  extractDocxText,
  parseDelimitedTable,
  parseJupyterNotebook,
  tokenizeCodeLine,
} from '../utils/docParser';
import { useEdith } from '../context/EdithContext';

interface DocumentCodeContentProps {
  item: MediaItem;
  mediaUrl: string | null;
  searchOpen: boolean;
  onToggleSearch: (open: boolean) => void;
  onPrevFile: () => void;
  onNextFile: () => void;
}

function renderHighlightedText(
  text: string,
  query: string,
  activeMatchIndex: number,
  matchCounterRef: { count: number },
  baseCls = ''
): React.ReactNode {
  if (!query.trim()) {
    return baseCls ? <span className={baseCls}>{text}</span> : text;
  }
  const q = query.toLowerCase();
  const lower = text.toLowerCase();
  const parts: React.ReactNode[] = [];
  let cursor = 0;
  let idx = lower.indexOf(q, cursor);
  while (idx !== -1) {
    if (idx > cursor) {
      parts.push(text.slice(cursor, idx));
    }
    const myIdx = matchCounterRef.count;
    matchCounterRef.count += 1;
    const isCurrent = myIdx === activeMatchIndex;
    parts.push(
      <mark
        key={`m_${myIdx}_${idx}`}
        data-doc-match-idx={myIdx}
        className={`rounded px-0.5 text-inherit ${
          isCurrent ? 'bg-sky-400/60 ring-1 ring-sky-300' : 'bg-sky-500/35'
        }`}
      >
        {text.slice(idx, idx + query.length)}
      </mark>
    );
    cursor = idx + query.length;
    idx = lower.indexOf(q, cursor);
  }
  if (cursor < text.length) {
    parts.push(text.slice(cursor));
  }
  return baseCls ? <span className={baseCls}>{parts}</span> : <>{parts}</>;
}

export const DocumentCodeContent: React.FC<DocumentCodeContentProps> = ({
  item,
  mediaUrl,
  searchOpen,
  onToggleSearch,
  onPrevFile,
  onNextFile,
}) => {
  const { showToast } = useEdith();
  const [textBody, setTextBody] = useState<string>('');
  const [loading, setLoading] = useState(true);
  const [wordWrap, setWordWrap] = useState(false);

  // Word Search State
  const [searchQuery, setSearchQuery] = useState('');
  const [activeMatchIdx, setActiveMatchIdx] = useState(0);

  // Native Android PDF Page Renderer State
  const [pdfPageIdx, setPdfPageIdx] = useState(0);
  const [pdfPageCount, setPdfPageCount] = useState(0);
  const [pdfPageUrl, setPdfPageUrl] = useState<string | null>(null);
  const [pdfNativeFailed, setPdfNativeFailed] = useState(false);
  const [pdfZoom, setPdfZoom] = useState(1);

  // Scroll & Right-Edge Blue Slider State
  const scrollContainerRef = useRef<HTMLDivElement | null>(null);
  const sliderTrackRef = useRef<HTMLDivElement | null>(null);
  const [scrollRatio, setScrollRatio] = useState(0);
  const [sliderDragging, setSliderDragging] = useState(false);

  const ext = item.name.split('.').pop()?.toLowerCase() || '';
  const isPdf = ext === 'pdf' || item.mimeType === 'application/pdf';
  const isDocx = ext === 'docx' || ext === 'doc';
  const isCsv = ext === 'csv';
  const isTsv = ext === 'tsv';
  const isNotebook = ext === 'ipynb';
  const isMarkdown = ext === 'md' || ext === 'markdown';

  useEffect(() => {
    setSearchQuery('');
    setActiveMatchIdx(0);
    setPdfPageIdx(0);
    setPdfPageCount(0);
    setPdfPageUrl(null);
    setPdfNativeFailed(false);
    setPdfZoom(1);
    setScrollRatio(0);
    if (scrollContainerRef.current) {
      scrollContainerRef.current.scrollTop = 0;
    }
  }, [item.id]);

  // Load Document/Code text OR PDF page
  useEffect(() => {
    let cancelled = false;
    setLoading(true);

    (async () => {
      if (isPdf) {
        if (isNativeAndroid()) {
          const res = await renderNativePdfPage(item, pdfPageIdx);
          if (!cancelled) {
            if (res.ok && res.pageUrl) {
              setPdfPageUrl(res.pageUrl);
              setPdfPageCount(res.pageCount);
              setPdfNativeFailed(false);
            } else {
              setPdfNativeFailed(true);
            }
            setLoading(false);
          }
        } else {
          setLoading(false);
        }
        return;
      }

      if (isNativeAndroid()) {
        const nativeText = await readNativeFileText(item);
        if (!cancelled && nativeText !== null) {
          setTextBody(nativeText);
          setLoading(false);
          return;
        }
      }

      let blob = await getMediaBlob(item.blobId || item.id);
      if (!blob && mediaUrl) {
        try {
          const resp = await fetch(mediaUrl);
          if (resp.ok) {
            blob = await resp.blob();
          }
        } catch {
          // ignore
        }
      }
      if (!blob || cancelled) {
        if (!cancelled) {
          setTextBody('');
          setLoading(false);
        }
        return;
      }

      if (isDocx) {
        const extracted = await extractDocxText(blob);
        if (!cancelled) {
          setTextBody(extracted);
          setLoading(false);
        }
      } else {
        const txt = await blob.text();
        if (!cancelled) {
          setTextBody(txt);
          setLoading(false);
        }
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [item, mediaUrl, isPdf, isDocx, pdfPageIdx]);

  // Sync slider ratio when switching PDF pages
  useEffect(() => {
    if (isPdf && pdfPageCount > 1) {
      setScrollRatio(pdfPageIdx / Math.max(1, pdfPageCount - 1));
    }
  }, [isPdf, pdfPageIdx, pdfPageCount]);

  const notebookCells = useMemo(() => {
    if (!isNotebook || !textBody) return null;
    return parseJupyterNotebook(textBody);
  }, [isNotebook, textBody]);

  const tableRows = useMemo(() => {
    if (!isCsv && !isTsv) return [];
    return parseDelimitedTable(textBody, isTsv ? '\t' : ',');
  }, [textBody, isCsv, isTsv]);

  const codeLines = useMemo(() => {
    if (item.mediaType !== 'code' || isNotebook) return [];
    return textBody.split(/\r?\n/);
  }, [item.mediaType, isNotebook, textBody]);

  const totalMatches = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q || isPdf) return 0;

    let searchable = textBody;
    if (notebookCells) {
      searchable = notebookCells
        .map((c) => `${c.source}\n${c.outputs.join('\n')}`)
        .join('\n');
    } else if (isCsv || isTsv) {
      searchable = tableRows.map((r) => r.join('\t')).join('\n');
    }

    const lower = searchable.toLowerCase();
    let count = 0;
    let pos = lower.indexOf(q);
    while (pos !== -1) {
      count += 1;
      pos = lower.indexOf(q, pos + q.length);
    }
    return count;
  }, [searchQuery, isPdf, textBody, notebookCells, isCsv, isTsv, tableRows]);

  useEffect(() => {
    if (totalMatches === 0) {
      setActiveMatchIdx(0);
    } else if (activeMatchIdx >= totalMatches) {
      setActiveMatchIdx(0);
    }
  }, [totalMatches, activeMatchIdx]);

  useEffect(() => {
    if (!searchQuery.trim() || totalMatches === 0) return;
    const container = scrollContainerRef.current;
    if (!container) return;
    const target = container.querySelector(
      `[data-doc-match-idx="${activeMatchIdx}"]`
    ) as HTMLElement | null;
    target?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, [activeMatchIdx, searchQuery, totalMatches]);

  const handleContainerScroll = useCallback(() => {
    const el = scrollContainerRef.current;
    if (!el) return;
    const maxScroll = Math.max(1, el.scrollHeight - el.clientHeight);
    setScrollRatio(Math.max(0, Math.min(1, el.scrollTop / maxScroll)));
  }, []);

  const handleBlueSliderPointer = useCallback(
    (clientY: number) => {
      const track = sliderTrackRef.current;
      if (!track) return;
      const rect = track.getBoundingClientRect();
      const ratio = Math.max(0, Math.min(1, (clientY - rect.top) / Math.max(1, rect.height)));
      setScrollRatio(ratio);

      if (isPdf && isNativeAndroid() && !pdfNativeFailed && pdfPageCount > 1) {
        const nextPage = Math.min(pdfPageCount - 1, Math.round(ratio * (pdfPageCount - 1)));
        setPdfPageIdx(nextPage);
        return;
      }

      const scroller = scrollContainerRef.current;
      if (!scroller) return;
      const maxScroll = Math.max(0, scroller.scrollHeight - scroller.clientHeight);
      scroller.scrollTop = ratio * maxScroll;
    },
    [isPdf, pdfNativeFailed, pdfPageCount]
  );

  const matchCounter: { count: number } = { count: 0 };
  const activeSearch = searchQuery.trim();

  return (
    <div
      className="w-full h-full pt-20 pb-3 px-2.5 pr-9 flex flex-col relative select-text touch-auto"
      onPointerDown={(e) => e.stopPropagation()}
    >
      {/* Main Document / Code / PDF Surface */}
      {isPdf ? (
        isNativeAndroid() && !pdfNativeFailed ? (
          <div className="flex-1 flex flex-col bg-zinc-950 rounded-2xl border border-white/10 overflow-hidden min-h-0">
            <div className="px-3 py-2 bg-zinc-900/90 border-b border-white/10 flex items-center justify-between text-xs gap-2">
              <span className="font-mono-num text-white/85 shrink-0">
                Page {pdfPageIdx + 1} / {Math.max(1, pdfPageCount)}
              </span>
              <div className="flex items-center gap-1 shrink-0">
                <button
                  type="button"
                  disabled={pdfZoom <= 1}
                  onClick={() => setPdfZoom((z) => Math.max(1, Number((z - 0.5).toFixed(1))))}
                  aria-label="Zoom out PDF"
                  className="p-1.5 rounded-lg bg-white/10 disabled:opacity-35"
                >
                  <ZoomOut className="w-3.5 h-3.5" />
                </button>
                <span className="font-mono-num text-[11px] w-8 text-center text-white/75">
                  {pdfZoom}×
                </span>
                <button
                  type="button"
                  disabled={pdfZoom >= 3}
                  onClick={() => setPdfZoom((z) => Math.min(3, Number((z + 0.5).toFixed(1))))}
                  aria-label="Zoom in PDF"
                  className="p-1.5 rounded-lg bg-white/10 disabled:opacity-35"
                >
                  <ZoomIn className="w-3.5 h-3.5" />
                </button>
                <button
                  type="button"
                  disabled={pdfPageIdx <= 0}
                  onClick={() => setPdfPageIdx((p) => Math.max(0, p - 1))}
                  className="px-2 py-1 rounded-lg bg-white/10 disabled:opacity-35 flex items-center gap-0.5"
                >
                  <ChevronLeft className="w-3.5 h-3.5" />
                  <span>Prev</span>
                </button>
                <button
                  type="button"
                  disabled={pdfPageCount > 0 && pdfPageIdx >= pdfPageCount - 1}
                  onClick={() => setPdfPageIdx((p) => p + 1)}
                  className="px-2 py-1 rounded-lg bg-white/10 disabled:opacity-35 flex items-center gap-0.5"
                >
                  <span>Next</span>
                  <ChevronRight className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
            <div
              ref={scrollContainerRef}
              onScroll={handleContainerScroll}
              className="flex-1 overflow-auto p-2 bg-zinc-900 flex items-start justify-center"
            >
              {loading ? (
                <div className="my-auto text-xs text-white/70">Rendering PDF page...</div>
              ) : pdfPageUrl ? (
                <img
                  src={pdfPageUrl}
                  alt={`${item.name} page ${pdfPageIdx + 1}`}
                  style={{ width: `${pdfZoom * 100}%` }}
                  className="max-w-none h-auto object-contain rounded-lg shadow-lg bg-white my-auto"
                />
              ) : (
                <div className="my-auto text-xs text-white/60">Unable to render PDF page.</div>
              )}
            </div>
          </div>
        ) : mediaUrl ? (
          <iframe
            src={mediaUrl}
            title={item.name}
            className="w-full flex-1 rounded-2xl bg-white border border-white/10"
          />
        ) : (
          <div className="flex-1 flex items-center justify-center text-sm text-white/70">
            Loading PDF...
          </div>
        )
      ) : loading ? (
        <div className="flex-1 flex items-center justify-center text-sm text-white/70">
          Loading {item.name}...
        </div>
      ) : (
        <>
          {/* Floating Word Search Bar */}
          {searchOpen && (
            <div className="mb-2 px-2.5 py-1.5 rounded-xl bg-slate-900/95 border border-sky-500/40 flex items-center gap-2 shadow-lg">
              <Search className="w-3.5 h-3.5 text-sky-400 shrink-0" />
              <input
                type="text"
                autoFocus
                value={searchQuery}
                onChange={(e) => {
                  setSearchQuery(e.target.value);
                  setActiveMatchIdx(0);
                }}
                placeholder="Find word in file..."
                className="flex-1 bg-transparent text-xs text-white placeholder:text-slate-400 focus:outline-none min-w-0"
              />
              {activeSearch && (
                <span className="text-[11px] font-mono-num text-sky-300 shrink-0">
                  {totalMatches === 0 ? '0 / 0' : `${activeMatchIdx + 1} / ${totalMatches}`}
                </span>
              )}
              <div className="flex items-center gap-0.5 shrink-0">
                <button
                  type="button"
                  disabled={totalMatches === 0}
                  onClick={() =>
                    setActiveMatchIdx((i) => (i - 1 + totalMatches) % Math.max(1, totalMatches))
                  }
                  aria-label="Previous match"
                  className="p-1 rounded hover:bg-white/10 disabled:opacity-35"
                >
                  <ChevronUp className="w-3.5 h-3.5" />
                </button>
                <button
                  type="button"
                  disabled={totalMatches === 0}
                  onClick={() => setActiveMatchIdx((i) => (i + 1) % Math.max(1, totalMatches))}
                  aria-label="Next match"
                  className="p-1 rounded hover:bg-white/10 disabled:opacity-35"
                >
                  <ChevronDown className="w-3.5 h-3.5" />
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setSearchQuery('');
                    onToggleSearch(false);
                  }}
                  aria-label="Close word search"
                  className="p-1 rounded hover:bg-white/10 text-slate-400"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
          )}

          {/* Jupyter Notebook (.ipynb) Reader */}
          {isNotebook && notebookCells ? (
            <div
              ref={scrollContainerRef}
              onScroll={handleContainerScroll}
              className="flex-1 overflow-auto rounded-2xl bg-[#0b0e14] border border-white/10 p-3 space-y-3"
            >
              <div className="flex items-center justify-between pb-2 border-b border-white/10">
                <span className="text-xs font-mono-num text-sky-300">
                  Jupyter Notebook · {notebookCells.length} cells
                </span>
                <button
                  type="button"
                  onClick={async () => {
                    await navigator.clipboard?.writeText(textBody);
                    showToast('Notebook JSON copied');
                  }}
                  className="px-2.5 py-1 rounded-lg bg-white/10 text-xs flex items-center gap-1"
                >
                  <Copy className="w-3 h-3" />
                  <span>Copy</span>
                </button>
              </div>

              {notebookCells.map((cell, cIdx) => (
                <div
                  key={cIdx}
                  className={`rounded-xl border p-3 ${
                    cell.cellType === 'code'
                      ? 'bg-slate-900/90 border-white/10'
                      : 'bg-slate-800/45 border-white/5'
                  }`}
                >
                  <div className="text-[10px] font-mono-num text-slate-400 mb-1.5">
                    {cell.cellType === 'code'
                      ? `In [${cell.executionCount ?? cIdx + 1}]:`
                      : 'Markdown'}
                  </div>

                  {cell.cellType === 'code' ? (
                    <div className="font-mono-num text-xs leading-5 overflow-x-auto">
                      {cell.source.split(/\r?\n/).map((line, lIdx) => (
                        <div key={lIdx} className="whitespace-pre-wrap">
                          {tokenizeCodeLine(line).map((tk, tIdx) => {
                            const cls =
                              tk.type === 'comment'
                                ? 'text-slate-500 italic'
                                : tk.type === 'string'
                                ? 'text-emerald-400'
                                : tk.type === 'keyword'
                                ? 'text-violet-400 font-semibold'
                                : tk.type === 'number'
                                ? 'text-amber-300'
                                : tk.type === 'type'
                                ? 'text-sky-300'
                                : 'text-slate-200';
                            return (
                              <span key={tIdx} className={cls}>
                                {renderHighlightedText(tk.text, activeSearch, activeMatchIdx, matchCounter)}
                              </span>
                            );
                          })}
                        </div>
                      ))}
                    </div>
                  ) : (
                    <div className="text-xs sm:text-sm text-slate-200 whitespace-pre-wrap leading-relaxed">
                      {renderHighlightedText(cell.source, activeSearch, activeMatchIdx, matchCounter)}
                    </div>
                  )}

                  {cell.outputs.length > 0 && (
                    <div className="mt-2.5 pt-2 border-t border-white/10 font-mono-num text-[11px] text-emerald-300 whitespace-pre-wrap">
                      {cell.outputs.map((out, oIdx) => (
                        <div key={oIdx}>
                          {renderHighlightedText(out, activeSearch, activeMatchIdx, matchCounter)}
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              ))}
            </div>
          ) : item.mediaType === 'code' ? (
            /* Code Viewer with Syntax Highlighting + Line Numbers */
            <div className="flex-1 flex flex-col min-h-0">
              <div className="flex items-center justify-between px-3 py-2 rounded-t-2xl bg-slate-900 border border-white/10 border-b-0">
                <span className="text-xs font-mono-num text-slate-300">
                  {ext.toUpperCase()} · {codeLines.length} lines
                </span>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setWordWrap((w) => !w)}
                    className={`px-2.5 py-1 rounded-lg text-xs flex items-center gap-1 ${
                      wordWrap ? 'bg-blue-600 text-white' : 'bg-white/10 text-slate-300'
                    }`}
                  >
                    <WrapText className="w-3.5 h-3.5" />
                    <span>Wrap</span>
                  </button>
                  <button
                    type="button"
                    onClick={async () => {
                      await navigator.clipboard?.writeText(textBody);
                      showToast('Code copied');
                    }}
                    className="px-2.5 py-1 rounded-lg bg-white/10 text-slate-200 text-xs flex items-center gap-1"
                  >
                    <Copy className="w-3.5 h-3.5" />
                    <span>Copy</span>
                  </button>
                </div>
              </div>

              <div
                ref={scrollContainerRef}
                onScroll={handleContainerScroll}
                className="flex-1 overflow-auto rounded-b-2xl bg-[#0b0e14] border border-white/10 p-3 font-mono-num text-xs leading-6"
              >
                {codeLines.map((line, idx) => {
                  const tokens = tokenizeCodeLine(line);
                  return (
                    <div key={idx} className="flex items-start gap-3 hover:bg-white/5 px-1 rounded">
                      <span className="w-9 shrink-0 text-right select-none text-slate-600">
                        {idx + 1}
                      </span>
                      <span className={wordWrap ? 'whitespace-pre-wrap break-all' : 'whitespace-pre'}>
                        {tokens.length === 0 ? ' ' : null}
                        {tokens.map((tk, tIdx) => {
                          const cls =
                            tk.type === 'comment'
                              ? 'text-slate-500 italic'
                              : tk.type === 'string'
                              ? 'text-emerald-400'
                              : tk.type === 'keyword'
                              ? 'text-violet-400 font-semibold'
                              : tk.type === 'number'
                              ? 'text-amber-300'
                              : tk.type === 'type'
                              ? 'text-sky-300'
                              : 'text-slate-200';
                          return (
                            <span key={tIdx} className={cls}>
                              {renderHighlightedText(tk.text, activeSearch, activeMatchIdx, matchCounter)}
                            </span>
                          );
                        })}
                      </span>
                    </div>
                  );
                })}
              </div>
            </div>
          ) : isCsv || isTsv ? (
            /* CSV / TSV Spreadsheet Table */
            <div
              ref={scrollContainerRef}
              onScroll={handleContainerScroll}
              className="flex-1 overflow-auto rounded-2xl bg-[var(--bg-surface)] text-[var(--text-primary)] border border-white/15"
            >
              <table className="w-full text-left border-collapse text-xs font-mono-num">
                <tbody>
                  {tableRows.map((row, rIdx) => (
                    <tr
                      key={rIdx}
                      className={
                        rIdx === 0
                          ? 'bg-blue-600/20 font-bold sticky top-0'
                          : 'border-t border-[var(--border-subtle)]'
                      }
                    >
                      <td className="px-2.5 py-2 text-[var(--text-muted)] border-r border-[var(--border-subtle)] w-10">
                        {rIdx === 0 ? '#' : rIdx}
                      </td>
                      {row.map((cell, cIdx) => (
                        <td key={cIdx} className="px-3 py-2 whitespace-nowrap">
                          {renderHighlightedText(cell, activeSearch, activeMatchIdx, matchCounter)}
                        </td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            /* Markdown, DOCX, TXT, LOG Document Reader */
            <div
              ref={scrollContainerRef}
              onScroll={handleContainerScroll}
              className="flex-1 overflow-auto rounded-2xl bg-[var(--bg-surface)] text-[var(--text-primary)] border border-white/15 p-5 max-w-3xl w-full mx-auto"
            >
              <div className="flex items-center justify-between mb-3 pb-2 border-b border-[var(--border-subtle)]">
                <span className="text-xs font-mono-num text-[var(--text-muted)]">
                  {ext.toUpperCase()} Document
                </span>
                {mediaUrl && (
                  <a
                    href={mediaUrl}
                    download={item.name}
                    className="text-xs font-semibold text-blue-400 flex items-center gap-1"
                  >
                    <Download className="w-3.5 h-3.5" />
                    <span>Save</span>
                  </a>
                )}
              </div>

              {isMarkdown ? (
                <div className="space-y-2 text-sm leading-relaxed">
                  {textBody.split(/\r?\n/).map((line, i) => {
                    if (line.startsWith('# ')) {
                      return (
                        <h1 key={i} className="font-display text-xl font-bold pt-2">
                          {renderHighlightedText(line.slice(2), activeSearch, activeMatchIdx, matchCounter)}
                        </h1>
                      );
                    }
                    if (line.startsWith('## ')) {
                      return (
                        <h2 key={i} className="font-display text-base font-bold pt-2 text-blue-400">
                          {renderHighlightedText(line.slice(3), activeSearch, activeMatchIdx, matchCounter)}
                        </h2>
                      );
                    }
                    if (line.startsWith('- ')) {
                      return (
                        <p key={i} className="pl-3 text-[var(--text-secondary)]">
                          • {renderHighlightedText(line.slice(2), activeSearch, activeMatchIdx, matchCounter)}
                        </p>
                      );
                    }
                    return (
                      <p key={i} className="text-[var(--text-secondary)] min-h-[0.75rem]">
                        {renderHighlightedText(line, activeSearch, activeMatchIdx, matchCounter)}
                      </p>
                    );
                  })}
                </div>
              ) : textBody ? (
                <pre className="whitespace-pre-wrap text-xs sm:text-sm font-mono-num leading-relaxed text-[var(--text-primary)]">
                  {renderHighlightedText(textBody, activeSearch, activeMatchIdx, matchCounter)}
                </pre>
              ) : (
                <div className="py-12 text-center text-xs text-[var(--text-muted)]">
                  No readable text content found in this file.
                </div>
              )}
            </div>
          )}
        </>
      )}

      {/* Right-Edge Blue Vertical Scroll Slider + Top Previous-File Up Arrow + Bottom Next-File Down Arrow */}
      <div
        className="fixed right-1 top-24 bottom-5 w-7 z-30 flex flex-col items-center justify-between gap-2 select-none"
        onPointerDown={(e) => e.stopPropagation()}
      >
        <button
          type="button"
          onClick={onPrevFile}
          title="Previous file in folder"
          aria-label="Previous file"
          className="w-6.5 h-6.5 rounded-full bg-sky-500/90 hover:bg-sky-400 active:scale-90 text-slate-950 flex items-center justify-center shadow-lg shrink-0 transition-transform"
        >
          <ChevronUp className="w-4 h-4 stroke-[2.5]" />
        </button>

        <div
          ref={sliderTrackRef}
          onPointerDown={(e) => {
            e.currentTarget.setPointerCapture(e.pointerId);
            setSliderDragging(true);
            handleBlueSliderPointer(e.clientY);
          }}
          onPointerMove={(e) => {
            if (!sliderDragging) return;
            handleBlueSliderPointer(e.clientY);
          }}
          onPointerUp={() => setSliderDragging(false)}
          onPointerCancel={() => setSliderDragging(false)}
          className="flex-1 w-full flex justify-center touch-none cursor-ns-resize py-1"
          aria-label="Scroll document"
        >
          <div className="w-1 h-full rounded-full bg-sky-500/25 relative flex justify-center">
            <div
              style={{ top: `${Math.min(88, Math.round(scrollRatio * 88))}%` }}
              className={`absolute w-2.5 h-9 rounded-full transition-colors ${
                sliderDragging
                  ? 'bg-sky-300 shadow-[0_0_12px_#38bdf8]'
                  : 'bg-sky-400 shadow-[0_0_8px_#38bdf8]'
              }`}
            />
          </div>
        </div>

        <button
          type="button"
          onClick={onNextFile}
          title="Next file in folder"
          aria-label="Next file"
          className="w-6.5 h-6.5 rounded-full bg-sky-500/90 hover:bg-sky-400 active:scale-90 text-slate-950 flex items-center justify-center shadow-lg shrink-0 transition-transform"
        >
          <ChevronDown className="w-4 h-4 stroke-[2.5]" />
        </button>
      </div>
    </div>
  );
};
