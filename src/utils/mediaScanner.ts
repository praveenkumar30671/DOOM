import { MediaExifInfo, MediaItem, MediaType } from '../types/media';
import { isSystemFolderName, normalizeSystemFolderName } from './sorting';
import { saveMediaBlob } from '../db/indexedDb';

const IMAGE_EXT = /\.(png|jpe?g|webp|gif|bmp|avif|svg|heic|heif)$/i;
const VIDEO_EXT = /\.(mp4|webm|mov|mkv|m4v|avi|3gp)$/i;
const AUDIO_EXT = /\.(mp3|wav|ogg|m4a|flac|aac|opus)$/i;
const DOC_EXT = /\.(pdf|docx?|txt|md|markdown|log|csv|tsv)$/i;
const CODE_EXT = /\.(ipynb|py|kt|kts|java|ts|tsx|js|jsx|json|xml|html?|css|scss|sql|sh|bash|ya?ml|c|cpp|h|hpp|rs|go|swift|dart|gradle|toml|ini|env)$/i;
const APK_EXT = /\.apk$/i;
const ARCHIVE_EXT = /\.(zip|rar|7z|tar|gz)$/i;

export function detectMediaType(name: string, mime: string): MediaType | null {
  if (mime.startsWith('image/') || IMAGE_EXT.test(name)) return 'image';
  if (mime.startsWith('video/') || VIDEO_EXT.test(name)) return 'video';
  if (mime.startsWith('audio/') || AUDIO_EXT.test(name)) return 'audio';
  if (APK_EXT.test(name)) return 'apk';
  if (ARCHIVE_EXT.test(name)) return 'archive';
  if (CODE_EXT.test(name)) return 'code';
  if (mime === 'application/pdf' || mime.includes('wordprocessingml') || mime === 'text/csv' || DOC_EXT.test(name)) {
    return 'document';
  }
  if (mime.startsWith('text/')) return 'document';
  return null;
}

/**
 * Fast content hash using streaming chunks for large files to avoid locking RAM on mobile devices.
 */
export async function computeBlobHash(blob: Blob): Promise<string> {
  try {
    if (blob.size <= 8 * 1024 * 1024) {
      const buffer = await blob.arrayBuffer();
      const digest = await crypto.subtle.digest('SHA-256', buffer);
      return Array.from(new Uint8Array(digest))
        .map((b) => b.toString(16).padStart(2, '0'))
        .join('');
    }
    // For very large videos (>8MB), hash head + mid + tail slices + exact byte size
    const sliceSize = 256 * 1024;
    const midStart = Math.max(0, Math.floor(blob.size / 2) - sliceSize / 2);
    const tailStart = Math.max(0, blob.size - sliceSize);
    const [head, mid, tail] = await Promise.all([
      blob.slice(0, sliceSize).arrayBuffer(),
      blob.slice(midStart, midStart + sliceSize).arrayBuffer(),
      blob.slice(tailStart, blob.size).arrayBuffer(),
    ]);
    const combined = new Uint8Array(head.byteLength + mid.byteLength + tail.byteLength + 16);
    combined.set(new Uint8Array(head), 0);
    combined.set(new Uint8Array(mid), head.byteLength);
    combined.set(new Uint8Array(tail), head.byteLength + mid.byteLength);
    new DataView(combined.buffer).setFloat64(combined.byteLength - 8, blob.size);
    const digest = await crypto.subtle.digest('SHA-256', combined);
    return Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('');
  } catch {
    return `${blob.size}_${blob.type}`;
  }
}

/**
 * Lightweight pure-JS JPEG EXIF parser (reads Make, Model, Orientation, DateTimeOriginal).
 */
async function extractJpegExif(blob: Blob): Promise<MediaExifInfo | undefined> {
  try {
    const headerSlice = await blob.slice(0, 65536).arrayBuffer();
    const view = new DataView(headerSlice);
    if (view.byteLength < 12 || view.getUint16(0, false) !== 0xffd8) return undefined;

    let offset = 2;
    while (offset + 4 < view.byteLength) {
      const marker = view.getUint16(offset, false);
      offset += 2;
      if (marker === 0xffe1) {
        if (offset + 10 >= view.byteLength) break;
        const exifHeader = view.getUint32(offset + 2, false);
        if (exifHeader !== 0x45786966) break; // "Exif"
        const tiffStart = offset + 8;
        const endian = view.getUint16(tiffStart, false);
        const le = endian === 0x4949;
        if (endian !== 0x4949 && endian !== 0x4d4d) break;
        const ifdOffset = view.getUint32(tiffStart + 4, le);
        const dirStart = tiffStart + ifdOffset;
        if (dirStart + 2 > view.byteLength) break;
        const entries = view.getUint16(dirStart, le);
        const info: MediaExifInfo = {};

        const readAscii = (valOffset: number, count: number) => {
          const abs = tiffStart + valOffset;
          if (abs + count > view.byteLength || count <= 0) return undefined;
          let s = '';
          for (let i = 0; i < count - 1; i++) {
            const ch = view.getUint8(abs + i);
            if (ch === 0) break;
            s += String.fromCharCode(ch);
          }
          return s.trim() || undefined;
        };

        for (let i = 0; i < entries; i++) {
          const entryPos = dirStart + 2 + i * 12;
          if (entryPos + 12 > view.byteLength) break;
          const tag = view.getUint16(entryPos, le);
          const count = view.getUint32(entryPos + 4, le);
          const valueOffset = view.getUint32(entryPos + 8, le);
          if (tag === 0x010f) info.cameraMake = readAscii(valueOffset, count);
          if (tag === 0x0110) info.cameraModel = readAscii(valueOffset, count);
          if (tag === 0x0112) info.orientation = view.getUint16(entryPos + 8, le);
          if (tag === 0x0132 || tag === 0x9003) info.dateTaken = readAscii(valueOffset, count);
        }
        return Object.keys(info).length > 0 ? info : undefined;
      }
      if ((marker & 0xff00) !== 0xff00) break;
      const segLen = view.getUint16(offset, false);
      offset += segLen;
    }
  } catch {
    // Ignore malformed EXIF
  }
  return undefined;
}

/**
 * Lightweight ID3v2 parser for MP3 album art, title/artist/album extraction.
 */
async function extractAudioTagsAndArt(blob: Blob): Promise<{
  artist?: string;
  album?: string;
  artworkDataUrl?: string;
}> {
  try {
    const head = await blob.slice(0, 512 * 1024).arrayBuffer();
    const bytes = new Uint8Array(head);
    if (bytes.length < 10 || bytes[0] !== 0x49 || bytes[1] !== 0x44 || bytes[2] !== 0x33) {
      return {};
    }
    const version = bytes[3];
    const tagSize =
      ((bytes[6] & 0x7f) << 21) |
      ((bytes[7] & 0x7f) << 14) |
      ((bytes[8] & 0x7f) << 7) |
      (bytes[9] & 0x7f);
    const limit = Math.min(bytes.length, 10 + tagSize);
    let pos = 10;
    let artist: string | undefined;
    let album: string | undefined;
    let artworkDataUrl: string | undefined;

    while (pos + 10 < limit) {
      const frameId = String.fromCharCode(bytes[pos], bytes[pos + 1], bytes[pos + 2], bytes[pos + 3]);
      if (!/^[A-Z0-9]{4}$/.test(frameId)) break;
      const frameSize =
        version === 4
          ? ((bytes[pos + 4] & 0x7f) << 21) |
            ((bytes[pos + 5] & 0x7f) << 14) |
            ((bytes[pos + 6] & 0x7f) << 7) |
            (bytes[pos + 7] & 0x7f)
          : (bytes[pos + 4] << 24) |
            (bytes[pos + 5] << 16) |
            (bytes[pos + 6] << 8) |
            bytes[pos + 7];
      const dataStart = pos + 10;
      const dataEnd = Math.min(limit, dataStart + frameSize);
      if (frameSize <= 0 || dataEnd <= dataStart) break;

      if (frameId === 'TPE1' || frameId === 'TALB') {
        const encoding = bytes[dataStart];
        const raw = bytes.slice(dataStart + 1, dataEnd);
        const text = new TextDecoder(encoding === 1 || encoding === 2 ? 'utf-16' : 'utf-8')
          .decode(raw)
          .replace(/\0/g, '')
          .trim();
        if (frameId === 'TPE1' && text) artist = text;
        if (frameId === 'TALB' && text) album = text;
      } else if (frameId === 'APIC' && !artworkDataUrl) {
        let idx = dataStart + 1; // skip encoding
        let mime = '';
        while (idx < dataEnd && bytes[idx] !== 0) {
          mime += String.fromCharCode(bytes[idx++]);
        }
        idx += 2; // skip null + picture type
        if (bytes[dataStart] === 1 || bytes[dataStart] === 2) {
          while (idx + 1 < dataEnd && !(bytes[idx] === 0 && bytes[idx + 1] === 0)) idx += 2;
          idx += 2;
        } else {
          while (idx < dataEnd && bytes[idx] !== 0) idx++;
          idx += 1;
        }
        if (idx < dataEnd) {
          const imgBlob = new Blob([bytes.slice(idx, dataEnd)], { type: mime || 'image/jpeg' });
          const thumb = await makeThumbnailFromImageBlob(imgBlob);
          if (thumb.thumbUrl) artworkDataUrl = thumb.thumbUrl;
        }
      }
      pos = dataEnd;
    }

    return { artist, album, artworkDataUrl };
  } catch {
    return {};
  }
}

function makeThumbnailFromImageBlob(blob: Blob): Promise<{
  thumbUrl: string;
  width: number;
  height: number;
}> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(blob);
    const img = new Image();
    img.onload = () => {
      const size = 240;
      const canvas = document.createElement('canvas');
      canvas.width = size;
      canvas.height = size;
      const ctx = canvas.getContext('2d');
      if (ctx) {
        const scale = Math.max(size / img.width, size / img.height);
        const w = img.width * scale;
        const h = img.height * scale;
        ctx.drawImage(img, (size - w) / 2, (size - h) / 2, w, h);
      }
      const thumbUrl = canvas.toDataURL('image/jpeg', 0.72);
      const width = img.naturalWidth || 1080;
      const height = img.naturalHeight || 1920;
      URL.revokeObjectURL(url);
      resolve({ thumbUrl, width, height });
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      resolve({ thumbUrl: '', width: 0, height: 0 });
    };
    img.src = url;
  });
}

function makeThumbnailAndMetaFromVideoBlob(blob: Blob): Promise<{
  thumbUrl: string;
  durationMs: number;
  width: number;
  height: number;
}> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(blob);
    const video = document.createElement('video');
    video.muted = true;
    video.playsInline = true;
    video.preload = 'metadata';

    let settled = false;
    const finish = (thumbUrl: string, durationMs: number, width: number, height: number) => {
      if (settled) return;
      settled = true;
      URL.revokeObjectURL(url);
      resolve({ thumbUrl, durationMs, width, height });
    };

    const timer = window.setTimeout(() => {
      finish('', Math.round((video.duration || 0) * 1000), video.videoWidth || 720, video.videoHeight || 1280);
    }, 2600);

    video.onloadeddata = () => {
      const targetTime = video.duration && isFinite(video.duration) ? Math.min(0.6, video.duration * 0.15) : 0;
      try {
        video.currentTime = targetTime;
      } catch {
        // Ignore seek errors
      }
    };

    video.onseeked = () => {
      window.clearTimeout(timer);
      const size = 240;
      const canvas = document.createElement('canvas');
      canvas.width = size;
      canvas.height = size;
      const ctx = canvas.getContext('2d');
      let thumbUrl = '';
      if (ctx && video.videoWidth > 0 && video.videoHeight > 0) {
        const scale = Math.max(size / video.videoWidth, size / video.videoHeight);
        const w = video.videoWidth * scale;
        const h = video.videoHeight * scale;
        ctx.drawImage(video, (size - w) / 2, (size - h) / 2, w, h);
        thumbUrl = canvas.toDataURL('image/jpeg', 0.72);
      }
      finish(
        thumbUrl,
        Math.round((video.duration || 0) * 1000),
        video.videoWidth || 720,
        video.videoHeight || 1280
      );
    };

    video.onerror = () => {
      window.clearTimeout(timer);
      finish('', 0, 0, 0);
    };

    video.src = url;
  });
}

function getAudioDuration(blob: Blob): Promise<number> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(blob);
    const audio = new Audio();
    const timer = window.setTimeout(() => {
      URL.revokeObjectURL(url);
      resolve(0);
    }, 2000);
    audio.onloadedmetadata = () => {
      window.clearTimeout(timer);
      const ms = Math.round((audio.duration || 0) * 1000);
      URL.revokeObjectURL(url);
      resolve(isFinite(ms) ? ms : 0);
    };
    audio.onerror = () => {
      window.clearTimeout(timer);
      URL.revokeObjectURL(url);
      resolve(0);
    };
    audio.src = url;
  });
}

function inferMimeType(name: string, fallbackType: MediaType): string {
  const lower = name.toLowerCase();
  if (lower.endsWith('.pdf')) return 'application/pdf';
  if (lower.endsWith('.docx')) return 'application/vnd.openxmlformats-officedocument.wordprocessingml.document';
  if (lower.endsWith('.doc')) return 'application/msword';
  if (lower.endsWith('.csv')) return 'text/csv';
  if (lower.endsWith('.tsv')) return 'text/tab-separated-values';
  if (lower.endsWith('.md') || lower.endsWith('.markdown')) return 'text/markdown';
  if (lower.endsWith('.json')) return 'application/json';
  if (fallbackType === 'video') return 'video/mp4';
  if (fallbackType === 'audio') return 'audio/mpeg';
  if (fallbackType === 'image') return 'image/jpeg';
  return 'text/plain';
}

function parseFolderHierarchy(relativePath: string): {
  folderName: string;
  parentGroup: string;
  isSystem: boolean;
  folderId: string;
} {
  const parts = relativePath.split('/').filter(Boolean);
  if (parts.length <= 1) {
    return {
      folderName: 'Downloads',
      parentGroup: 'System',
      isSystem: true,
      folderId: 'sys:downloads',
    };
  }
  const dirParts = parts.slice(0, -1);
  const rawFolderName = dirParts[dirParts.length - 1];
  const system = isSystemFolderName(rawFolderName);
  if (system) {
    const normalized = normalizeSystemFolderName(rawFolderName);
    return {
      folderName: normalized,
      parentGroup: 'System',
      isSystem: true,
      folderId: `sys:${normalized.toLowerCase()}`,
    };
  }
  const parentGroup = dirParts.length >= 2 ? dirParts[dirParts.length - 2] : 'Local Folders';
  return {
    folderName: rawFolderName,
    parentGroup,
    isSystem: false,
    folderId: `loc:${parentGroup}:${rawFolderName}`,
  };
}

export async function ingestDeviceFiles(
  files: { file: File; relativePath: string }[]
): Promise<MediaItem[]> {
  const results: MediaItem[] = [];
  const now = Date.now();
  const BATCH_SIZE = 4;

  const processOne = async ({ file, relativePath }: { file: File; relativePath: string }): Promise<MediaItem | null> => {
    const mediaType = detectMediaType(file.name, file.type);
    if (!mediaType) return null;

    const id = `media_${now}_${Math.random().toString(36).slice(2, 9)}`;
    const { folderName, parentGroup, isSystem, folderId } = parseFolderHierarchy(
      relativePath || file.webkitRelativePath || file.name
    );

    let thumbUrl = '';
    let durationMs = 0;
    let width = 0;
    let height = 0;
    let artist: string | undefined;
    let album: string | undefined;
    let exif: MediaExifInfo | undefined;

    if (mediaType === 'image') {
      const [meta, parsedExif] = await Promise.all([
        makeThumbnailFromImageBlob(file),
        extractJpegExif(file),
      ]);
      thumbUrl = meta.thumbUrl;
      width = meta.width;
      height = meta.height;
      exif = parsedExif;
    } else if (mediaType === 'video') {
      const meta = await makeThumbnailAndMetaFromVideoBlob(file);
      thumbUrl = meta.thumbUrl;
      durationMs = meta.durationMs;
      width = meta.width;
      height = meta.height;
    } else if (mediaType === 'audio') {
      const [dur, tags] = await Promise.all([
        getAudioDuration(file),
        extractAudioTagsAndArt(file),
      ]);
      durationMs = dur;
      artist = tags.artist;
      album = tags.album;
      thumbUrl = tags.artworkDataUrl || '';
    }

    const contentHash = await computeBlobHash(file);
    await saveMediaBlob(id, file);

    return {
      id,
      name: file.name,
      mimeType: file.type || inferMimeType(file.name, mediaType),
      mediaType,
      folderId,
      folderName,
      parentGroup,
      isSystemFolder: isSystem,
      relativePath: relativePath || file.name,
      sizeBytes: file.size,
      durationMs,
      width,
      height,
      dateAdded: now,
      dateModified: file.lastModified || now,
      lastPositionMs: 0,
      lastPlayedAt: 0,
      isFavorite: false,
      isTrashed: false,
      trashedAtMs: null,
      expiresAtMs: null,
      isVaulted: false,
      contentHash,
      thumbnailDataUrl: thumbUrl || undefined,
      blobId: id,
      sourceKind: 'indexeddb',
      artist,
      album,
      exif,
    };
  };

  for (let i = 0; i < files.length; i += BATCH_SIZE) {
    const chunk = files.slice(i, i + BATCH_SIZE);
    const processed = await Promise.all(chunk.map(processOne));
    for (const item of processed) {
      if (item) results.push(item);
    }
    // Yield to browser UI thread between chunks
    await new Promise((r) => setTimeout(r, 0));
  }

  return results;
}

export async function pickDirectoryViaFileSystemApi(): Promise<{ file: File; relativePath: string }[]> {
  const win = window as unknown as {
    showDirectoryPicker?: () => Promise<FileSystemDirectoryHandle>;
  };
  if (!win.showDirectoryPicker) {
    throw new Error('UNSUPPORTED');
  }
  const root = await win.showDirectoryPicker();
  const collected: { file: File; relativePath: string }[] = [];

  async function walk(dir: FileSystemDirectoryHandle, prefix: string) {
    const iter = (dir as unknown as { values: () => AsyncIterable<FileSystemHandle> }).values();
    for await (const handle of iter) {
      if (handle.kind === 'file') {
        const fileHandle = handle as FileSystemFileHandle;
        const file = await fileHandle.getFile();
        collected.push({ file, relativePath: `${prefix}/${file.name}` });
      } else if (handle.kind === 'directory') {
        await walk(handle as FileSystemDirectoryHandle, `${prefix}/${handle.name}`);
      }
    }
  }

  await walk(root, root.name);
  return collected;
}

// --- Explicit Manual Demo Library (Only created if user manually taps Add Test Files) ---

function renderImageBlob(
  title: string,
  palette: [string, string, string],
  shape: 'horizon' | 'prism' | 'rings' | 'grid'
): Promise<Blob> {
  return new Promise((resolve) => {
    const canvas = document.createElement('canvas');
    canvas.width = 720;
    canvas.height = 1080;
    const ctx = canvas.getContext('2d')!;
    const grad = ctx.createLinearGradient(0, 0, 720, 1080);
    grad.addColorStop(0, palette[0]);
    grad.addColorStop(0.55, palette[1]);
    grad.addColorStop(1, palette[2]);
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, 720, 1080);

    ctx.globalAlpha = 0.25;
    if (shape === 'rings') {
      for (let r = 80; r <= 340; r += 65) {
        ctx.beginPath();
        ctx.arc(360, 480, r, 0, Math.PI * 2);
        ctx.lineWidth = 14;
        ctx.strokeStyle = '#ffffff';
        ctx.stroke();
      }
    } else if (shape === 'prism') {
      ctx.fillStyle = '#ffffff';
      ctx.beginPath();
      ctx.moveTo(360, 180);
      ctx.lineTo(620, 720);
      ctx.lineTo(100, 720);
      ctx.closePath();
      ctx.fill();
    } else if (shape === 'grid') {
      ctx.strokeStyle = '#ffffff';
      ctx.lineWidth = 2;
      for (let x = 60; x < 720; x += 60) {
        ctx.beginPath();
        ctx.moveTo(x, 0);
        ctx.lineTo(x, 1080);
        ctx.stroke();
      }
      for (let y = 60; y < 1080; y += 60) {
        ctx.beginPath();
        ctx.moveTo(0, y);
        ctx.lineTo(720, y);
        ctx.stroke();
      }
    } else {
      ctx.fillStyle = '#ffffff';
      ctx.beginPath();
      ctx.arc(360, 440, 160, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.globalAlpha = 1;

    ctx.fillStyle = 'rgba(0,0,0,0.42)';
    ctx.fillRect(0, 860, 720, 220);
    ctx.fillStyle = '#ffffff';
    ctx.font = 'bold 42px sans-serif';
    ctx.fillText(title, 48, 950);
    ctx.font = '24px monospace';
    ctx.fillStyle = 'rgba(255,255,255,0.75)';
    ctx.fillText('720 × 1080 · Sample', 48, 1002);

    canvas.toBlob((blob) => resolve(blob || new Blob()), 'image/jpeg', 0.88);
  });
}

function createWavBlob(freqHz: number, chordHz: number, durationSec: number): Blob {
  const sampleRate = 22050;
  const numSamples = Math.floor(sampleRate * durationSec);
  const buffer = new ArrayBuffer(44 + numSamples * 2);
  const view = new DataView(buffer);

  const writeStr = (offset: number, s: string) => {
    for (let i = 0; i < s.length; i++) view.setUint8(offset + i, s.charCodeAt(i));
  };

  writeStr(0, 'RIFF');
  view.setUint32(4, 36 + numSamples * 2, true);
  writeStr(8, 'WAVE');
  writeStr(12, 'fmt ');
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, 1, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * 2, true);
  view.setUint16(32, 2, true);
  view.setUint16(34, 16, true);
  writeStr(36, 'data');
  view.setUint32(40, numSamples * 2, true);

  for (let i = 0; i < numSamples; i++) {
    const t = i / sampleRate;
    const env = Math.min(1, t * 8) * Math.min(1, (durationSec - t) * 4);
    const pulse = 0.7 + 0.3 * Math.sin(2 * Math.PI * 2 * t);
    const sample =
      0.32 *
      env *
      pulse *
      (Math.sin(2 * Math.PI * freqHz * t) + 0.5 * Math.sin(2 * Math.PI * chordHz * t));
    view.setInt16(44 + i * 2, Math.max(-1, Math.min(1, sample)) * 32767, true);
  }

  return new Blob([buffer], { type: 'audio/wav' });
}

function renderVideoBlob(
  label: string,
  colors: [string, string],
  durationMs = 2400
): Promise<Blob> {
  return new Promise((resolve) => {
    const canvas = document.createElement('canvas');
    canvas.width = 480;
    canvas.height = 854;
    const ctx = canvas.getContext('2d')!;

    if (typeof MediaRecorder === 'undefined' || !canvas.captureStream) {
      renderImageBlob(label, [colors[0], colors[1], '#09090B'], 'rings').then(resolve);
      return;
    }

    const stream = canvas.captureStream(24);
    const mimeType = MediaRecorder.isTypeSupported('video/webm;codecs=vp8')
      ? 'video/webm;codecs=vp8'
      : 'video/webm';
    const recorder = new MediaRecorder(stream, { mimeType });
    const chunks: BlobPart[] = [];
    recorder.ondataavailable = (e) => {
      if (e.data.size > 0) chunks.push(e.data);
    };
    recorder.onstop = () => {
      resolve(new Blob(chunks, { type: 'video/webm' }));
    };

    const start = performance.now();
    recorder.start();

    const draw = () => {
      const elapsed = performance.now() - start;
      const p = Math.min(1, elapsed / durationMs);

      const grad = ctx.createLinearGradient(0, 0, 480, 854);
      grad.addColorStop(0, colors[0]);
      grad.addColorStop(1, colors[1]);
      ctx.fillStyle = grad;
      ctx.fillRect(0, 0, 480, 854);

      const cx = 240 + Math.cos(p * Math.PI * 4) * 90;
      const cy = 380 + Math.sin(p * Math.PI * 2) * 110;
      ctx.fillStyle = 'rgba(255,255,255,0.22)';
      ctx.beginPath();
      ctx.arc(cx, cy, 110, 0, Math.PI * 2);
      ctx.fill();

      ctx.strokeStyle = 'rgba(255,255,255,0.65)';
      ctx.lineWidth = 4;
      ctx.beginPath();
      ctx.arc(240, 400, 140, 0, p * Math.PI * 2);
      ctx.stroke();

      ctx.fillStyle = '#ffffff';
      ctx.font = 'bold 30px sans-serif';
      ctx.fillText(label, 36, 700);
      ctx.font = '20px monospace';
      ctx.fillStyle = 'rgba(255,255,255,0.8)';
      ctx.fillText(`${(elapsed / 1000).toFixed(1)}s · 480×854`, 36, 742);

      if (elapsed < durationMs) {
        requestAnimationFrame(draw);
      } else {
        recorder.stop();
      }
    };
    requestAnimationFrame(draw);
  });
}

function createSimplePdfBlob(lines: string[]): Blob {
  const escaped = lines
    .map((l, i) => `BT /F1 14 Tf 50 ${740 - i * 24} Td (${l.replace(/[()\\]/g, '')}) Tj ET`)
    .join('\n');
  const stream = `${escaped}\n`;
  const pdf = `%PDF-1.4
1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj
2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj
3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >> endobj
4 0 obj << /Length ${stream.length} >> stream
${stream}endstream endobj
5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj
xref
0 6
0000000000 65535 f 
0000000009 00000 n 
0000000058 00000 n 
0000000115 00000 n 
0000000241 00000 n 
0000000500 00000 n 
trailer << /Size 6 /Root 1 0 R >>
startxref
570
%%EOF`;
  return new Blob([pdf], { type: 'application/pdf' });
}

export async function createPlayableTestLibrary(): Promise<MediaItem[]> {
  const now = Date.now();
  const specs: Array<{
    name: string;
    folderName: string;
    parentGroup: string;
    isSystem: boolean;
    type: MediaType;
    offsetDays: number;
    palette: [string, string, string];
    shape: 'horizon' | 'prism' | 'rings' | 'grid';
    freq?: number;
    chord?: number;
    favorite?: boolean;
    textContent?: string;
    pdfLines?: string[];
  }> = [
    {
      name: 'Sunset_Overlook.mp4',
      folderName: 'Camera',
      parentGroup: 'System',
      isSystem: true,
      type: 'video',
      offsetDays: 0,
      palette: ['#ea580c', '#1e1b4b', '#09090b'],
      shape: 'horizon',
      favorite: true,
    },
    {
      name: 'IMG_2026_Night_Sky.jpg',
      folderName: 'Camera',
      parentGroup: 'System',
      isSystem: true,
      type: 'image',
      offsetDays: 0,
      palette: ['#0f172a', '#1d4ed8', '#38bdf8'],
      shape: 'rings',
    },
    {
      name: 'Screenshot_UI_Layout.png',
      folderName: 'Screenshots',
      parentGroup: 'System',
      isSystem: true,
      type: 'image',
      offsetDays: 1,
      palette: ['#18181b', '#27272a', '#3f3f46'],
      shape: 'grid',
    },
    {
      name: 'City_Drift_Reel.webm',
      folderName: 'Downloads',
      parentGroup: 'System',
      isSystem: true,
      type: 'video',
      offsetDays: 1,
      palette: ['#2563eb', '#0f172a', '#020617'],
      shape: 'prism',
      favorite: true,
    },
    {
      name: 'Midnight_Synth_Loop.wav',
      folderName: 'Downloads',
      parentGroup: 'System',
      isSystem: true,
      type: 'audio',
      offsetDays: 2,
      palette: ['#7c3aed', '#0f172a', '#020617'],
      shape: 'rings',
      freq: 220,
      chord: 330,
    },
    {
      name: 'AI_ML_Notes.md',
      folderName: 'Downloads',
      parentGroup: 'System',
      isSystem: true,
      type: 'document',
      offsetDays: 1,
      palette: ['#1e293b', '#0f172a', '#020617'],
      shape: 'grid',
      favorite: true,
      textContent: `# AI & ML Study Notes\n\n## Core Architecture\n- Zero internet or cloud dependencies\n- Reels vertical & horizontal swipe playback\n- 30-day Recently Deleted with direct preview & restore\n- Document Viewer (PDF, DOCX, DOC, TXT, MD, LOG, CSV, TSV)\n- Jupyter .ipynb & Python/Code Viewer with syntax highlighting & in-file search\n`,
    },
    {
      name: 'Transformer_Train.ipynb',
      folderName: '1_AI_ML',
      parentGroup: 'Study_Projects',
      isSystem: false,
      type: 'code',
      offsetDays: 1,
      palette: ['#0f172a', '#1e3a8a', '#38bdf8'],
      shape: 'grid',
      textContent: JSON.stringify({
        cells: [
          {
            cell_type: 'markdown',
            source: ['# Neural Attention Training\n', 'Quick notebook reference for Transformer self-attention scaling.']
          },
          {
            cell_type: 'code',
            execution_count: 1,
            source: [
              'import math\n',
              'def scaled_attention_score(qk, d_k=64):\n',
              '    return qk / math.sqrt(d_k)\n',
              'print(scaled_attention_score(32.0))'
            ],
            outputs: [{ text: ['4.0\n'] }]
          }
        ]
      }, null, 2),
    },
    {
      name: 'Media_Inventory.csv',
      folderName: 'Downloads',
      parentGroup: 'System',
      isSystem: true,
      type: 'document',
      offsetDays: 2,
      palette: ['#065f46', '#064e3b', '#022c22'],
      shape: 'grid',
      textContent: `Folder,Category,Sorting,Retention\nCamera,Primary,Date Desc,Standard\nDownloads,Primary,Date Desc,Standard\n1_arun,Local,Natural Numeric,Standard\n1.3_sanjay,Local,Natural Numeric,Standard\nRecently Deleted,Trash,Expiry Asc,30 Days`,
    },
    {
      name: 'Doom_Architecture_Brief.pdf',
      folderName: 'Downloads',
      parentGroup: 'System',
      isSystem: true,
      type: 'document',
      offsetDays: 3,
      palette: ['#991b1b', '#450a0a', '#09090b'],
      shape: 'grid',
      pdfLines: [
        'Doom Offline Media & Document Hub',
        '100% local-first storage with zero cloud upload.',
        'Supports Video, Audio, Images, Documents, and AI/ML Code.',
      ],
    },
    {
      name: 'WA_Clip_Roadtrip.webm',
      folderName: 'WhatsApp',
      parentGroup: 'System',
      isSystem: true,
      type: 'video',
      offsetDays: 3,
      palette: ['#059669', '#064e3b', '#022c22'],
      shape: 'horizon',
    },
    {
      name: 'Studio_Portrait.jpg',
      folderName: 'Pictures',
      parentGroup: 'System',
      isSystem: true,
      type: 'image',
      offsetDays: 5,
      palette: ['#be123c', '#4c0519', '#09090b'],
      shape: 'prism',
    },
    {
      name: 'DCIM_Motion_Test.webm',
      folderName: 'DCIM',
      parentGroup: 'System',
      isSystem: true,
      type: 'video',
      offsetDays: 6,
      palette: ['#0284c7', '#0c4a6e', '#082f49'],
      shape: 'rings',
    },
    {
      name: 'EdithPlaybackService.kt',
      folderName: '1_Cars',
      parentGroup: 'Projects_A',
      isSystem: false,
      type: 'code',
      offsetDays: 2,
      palette: ['#4338ca', '#1e1b4b', '#09090b'],
      shape: 'grid',
      favorite: true,
      textContent: `package com.doom.media\n\nimport androidx.media3.exoplayer.ExoPlayer\nimport androidx.media3.session.MediaSessionService\n\nclass EdithPlaybackService : MediaSessionService() {\n  private var player: ExoPlayer? = null\n}`,
    },
    {
      name: 'Track_Day_Lap.webm',
      folderName: '1_Cars',
      parentGroup: 'Projects_A',
      isSystem: false,
      type: 'video',
      offsetDays: 4,
      palette: ['#dc2626', '#1e293b', '#09090b'],
      shape: 'prism',
    },
    {
      name: 'GT_Aero_Spec.jpg',
      folderName: '1.1_Sports',
      parentGroup: 'Projects_A',
      isSystem: false,
      type: 'image',
      offsetDays: 8,
      palette: ['#b91c1c', '#0f172a', '#020617'],
      shape: 'grid',
    },
    {
      name: 'Vintage_Coupe.jpg',
      folderName: '1.2_Classic',
      parentGroup: 'Projects_A',
      isSystem: false,
      type: 'image',
      offsetDays: 10,
      palette: ['#d97706', '#451a03', '#09090b'],
      shape: 'horizon',
    },
    {
      name: 'Reading_Notes.jpg',
      folderName: '2_Books',
      parentGroup: 'Projects_A',
      isSystem: false,
      type: 'image',
      offsetDays: 14,
      palette: ['#15803d', '#052e16', '#09090b'],
      shape: 'grid',
    },
    {
      name: 'Travel_Pack_13.webm',
      folderName: '13_Travel',
      parentGroup: 'Projects_A',
      isSystem: false,
      type: 'video',
      offsetDays: 20,
      palette: ['#0d9488', '#134e4a', '#042f2e'],
      shape: 'rings',
    },
    {
      name: 'Canvas_Tote.jpg',
      folderName: '1_Bags',
      parentGroup: 'Archive_B',
      isSystem: false,
      type: 'image',
      offsetDays: 18,
      palette: ['#7e22ce', '#3b0764', '#09090b'],
      shape: 'prism',
    },
    {
      name: 'Bassline_Session.wav',
      folderName: '3.1_Audio_Master',
      parentGroup: 'Archive_B',
      isSystem: false,
      type: 'audio',
      offsetDays: 12,
      palette: ['#2563eb', '#1e1b4b', '#09090b'],
      shape: 'rings',
      freq: 146.83,
      chord: 220,
      favorite: true,
    },
  ];

  const items: MediaItem[] = [];

  for (let i = 0; i < specs.length; i++) {
    const s = specs[i];
    const id = `seed_${now}_${i}`;
    const folderId = s.isSystem
      ? `sys:${s.folderName.toLowerCase()}`
      : `loc:${s.parentGroup}:${s.folderName}`;

    let blob: Blob;
    let thumbUrl = '';
    let durationMs = 0;
    let width = 720;
    let height = 1080;

    if (s.type === 'image') {
      blob = await renderImageBlob(s.name.replace(/\.[^.]+$/, ''), s.palette, s.shape);
      const meta = await makeThumbnailFromImageBlob(blob);
      thumbUrl = meta.thumbUrl;
      width = meta.width;
      height = meta.height;
    } else if (s.type === 'video') {
      blob = await renderVideoBlob(s.name.replace(/\.[^.]+$/, ''), [s.palette[0], s.palette[1]], 2200);
      const meta = await makeThumbnailAndMetaFromVideoBlob(blob);
      thumbUrl = meta.thumbUrl;
      durationMs = meta.durationMs || 2200;
      width = meta.width || 480;
      height = meta.height || 854;
      if (!thumbUrl) {
        const fallbackImg = await renderImageBlob(s.name.replace(/\.[^.]+$/, ''), s.palette, s.shape);
        thumbUrl = (await makeThumbnailFromImageBlob(fallbackImg)).thumbUrl;
      }
    } else if (s.type === 'audio') {
      blob = createWavBlob(s.freq || 220, s.chord || 330, 8);
      durationMs = 8000;
      const artImg = await renderImageBlob(s.name.replace(/\.[^.]+$/, ''), s.palette, 'rings');
      thumbUrl = (await makeThumbnailFromImageBlob(artImg)).thumbUrl;
    } else if (s.pdfLines) {
      blob = createSimplePdfBlob(s.pdfLines);
      width = 0;
      height = 0;
    } else {
      blob = new Blob([s.textContent || ''], { type: inferMimeType(s.name, s.type) });
      width = 0;
      height = 0;
    }

    const contentHash = await computeBlobHash(blob);
    await saveMediaBlob(id, blob);
    const ts = now - s.offsetDays * 24 * 60 * 60 * 1000 - i * 60000;

    items.push({
      id,
      name: s.name,
      mimeType: blob.type || inferMimeType(s.name, s.type),
      mediaType: s.type,
      folderId,
      folderName: s.folderName,
      parentGroup: s.parentGroup,
      isSystemFolder: s.isSystem,
      relativePath: s.isSystem ? `${s.folderName}/${s.name}` : `${s.parentGroup}/${s.folderName}/${s.name}`,
      sizeBytes: blob.size,
      durationMs,
      width,
      height,
      dateAdded: ts,
      dateModified: ts,
      lastPositionMs: s.type === 'video' && i === 0 ? 900 : 0,
      lastPlayedAt: s.type === 'video' && i === 0 ? now - 30000 : 0,
      isFavorite: Boolean(s.favorite),
      isTrashed: false,
      trashedAtMs: null,
      expiresAtMs: null,
      isVaulted: false,
      contentHash,
      thumbnailDataUrl: thumbUrl || undefined,
      blobId: id,
      sourceKind: 'demo',
      artist: s.type === 'audio' ? 'Doom Local Audio' : undefined,
      album: s.type === 'audio' ? s.folderName : undefined,
    });
  }

  return items;
}
