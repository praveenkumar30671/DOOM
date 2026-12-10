export interface CodeToken {
  type: 'comment' | 'string' | 'keyword' | 'number' | 'type' | 'plain';
  text: string;
}

export interface NotebookCell {
  cellType: 'markdown' | 'code' | 'raw';
  source: string;
  outputs: string[];
  executionCount?: number | null;
}

const CODE_KEYWORDS = new Set([
  'package', 'import', 'export', 'default', 'from', 'as', 'class', 'interface', 'struct',
  'enum', 'fun', 'fn', 'function', 'def', 'val', 'var', 'let', 'const', 'private', 'public',
  'protected', 'internal', 'override', 'open', 'abstract', 'static', 'final', 'async', 'await',
  'return', 'if', 'else', 'elif', 'for', 'while', 'when', 'switch', 'case', 'break', 'continue',
  'try', 'catch', 'except', 'finally', 'raise', 'throw', 'new', 'true', 'false', 'True', 'False',
  'null', 'nil', 'None', 'with', 'yield', 'lambda', 'self', 'super', 'in', 'is', 'not', 'and', 'or',
  'SELECT', 'FROM', 'WHERE', 'INSERT', 'UPDATE', 'DELETE', 'CREATE', 'TABLE', 'JOIN',
  'select', 'from', 'where', 'insert', 'update', 'delete', 'create', 'table', 'join',
]);

export function tokenizeCodeLine(line: string): CodeToken[] {
  const tokens: CodeToken[] = [];
  let i = 0;

  while (i < line.length) {
    if (
      (line[i] === '/' && line[i + 1] === '/') ||
      line[i] === '#' ||
      (line[i] === '-' && line[i + 1] === '-')
    ) {
      tokens.push({ type: 'comment', text: line.slice(i) });
      break;
    }

    if (line[i] === '"' || line[i] === "'" || line[i] === '`') {
      const quote = line[i];
      let j = i + 1;
      while (j < line.length && line[j] !== quote) {
        if (line[j] === '\\') j++;
        j++;
      }
      tokens.push({ type: 'string', text: line.slice(i, j + 1) });
      i = j + 1;
      continue;
    }

    if (/\d/.test(line[i]) && (i === 0 || !/[a-zA-Z_]/.test(line[i - 1]))) {
      let j = i;
      while (j < line.length && /[\d._a-fA-Fx]/.test(line[j])) j++;
      tokens.push({ type: 'number', text: line.slice(i, j) });
      i = j;
      continue;
    }

    if (/[a-zA-Z_$]/.test(line[i])) {
      let j = i;
      while (j < line.length && /[a-zA-Z0-9_$]/.test(line[j])) j++;
      const word = line.slice(i, j);
      if (CODE_KEYWORDS.has(word)) {
        tokens.push({ type: 'keyword', text: word });
      } else if (/^[A-Z][a-zA-Z0-9]*$/.test(word)) {
        tokens.push({ type: 'type', text: word });
      } else {
        tokens.push({ type: 'plain', text: word });
      }
      i = j;
      continue;
    }

    let j = i + 1;
    while (j < line.length && !/[a-zA-Z0-9_$"''`#/-]/.test(line[j])) {
      j++;
    }
    tokens.push({ type: 'plain', text: line.slice(i, j) });
    i = j;
  }

  return tokens;
}

export function parseJupyterNotebook(rawJson: string): NotebookCell[] | null {
  try {
    const parsed = JSON.parse(rawJson) as {
      cells?: Array<{
        cell_type?: string;
        source?: string[] | string;
        execution_count?: number | null;
        outputs?: Array<{
          text?: string[] | string;
          data?: Record<string, string[] | string>;
          ename?: string;
          evalue?: string;
        }>;
      }>;
    };
    if (!Array.isArray(parsed.cells)) return null;
    return parsed.cells.map((cell) => {
      const source = Array.isArray(cell.source)
        ? cell.source.join('')
        : cell.source || '';
      const outputs: string[] = [];
      for (const out of cell.outputs || []) {
        if (out.text) {
          outputs.push(Array.isArray(out.text) ? out.text.join('') : out.text);
        } else if (out.data?.['text/plain']) {
          const tp = out.data['text/plain'];
          outputs.push(Array.isArray(tp) ? tp.join('') : tp);
        } else if (out.ename) {
          outputs.push(`${out.ename}: ${out.evalue || ''}`);
        }
      }
      return {
        cellType:
          cell.cell_type === 'markdown'
            ? 'markdown'
            : cell.cell_type === 'code'
            ? 'code'
            : 'raw',
        source,
        outputs,
        executionCount: cell.execution_count ?? null,
      };
    });
  } catch {
    return null;
  }
}

export function parseDelimitedTable(text: string, delimiter: ',' | '\t'): string[][] {
  const rows: string[][] = [];
  let currentRow: string[] = [];
  let currentCell = '';
  let inQuotes = false;

  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (ch === '"') {
      if (inQuotes && text[i + 1] === '"') {
        currentCell += '"';
        i++;
      } else {
        inQuotes = !inQuotes;
      }
    } else if (ch === delimiter && !inQuotes) {
      currentRow.push(currentCell);
      currentCell = '';
    } else if ((ch === '\n' || ch === '\r') && !inQuotes) {
      if (ch === '\r' && text[i + 1] === '\n') i++;
      currentRow.push(currentCell);
      if (currentRow.some((c) => c.length > 0)) rows.push(currentRow);
      currentRow = [];
      currentCell = '';
    } else {
      currentCell += ch;
    }
  }
  if (currentCell.length > 0 || currentRow.length > 0) {
    currentRow.push(currentCell);
    rows.push(currentRow);
  }
  return rows;
}

export async function extractDocxText(blob: Blob): Promise<string> {
  try {
    const buf = await blob.arrayBuffer();
    const view = new DataView(buf);
    const bytes = new Uint8Array(buf);
    let offset = 0;

    while (offset + 30 <= bytes.length) {
      const sig = view.getUint32(offset, true);
      if (sig !== 0x04034b50) break;

      const compression = view.getUint16(offset + 8, true);
      const compSize = view.getUint32(offset + 18, true);
      const nameLen = view.getUint16(offset + 26, true);
      const extraLen = view.getUint16(offset + 28, true);

      const nameBytes = bytes.slice(offset + 30, offset + 30 + nameLen);
      const entryName = new TextDecoder().decode(nameBytes);
      const dataStart = offset + 30 + nameLen + extraLen;
      const dataEnd = dataStart + compSize;

      if (entryName === 'word/document.xml' && compSize > 0 && dataEnd <= bytes.length) {
        const compressedSlice = bytes.slice(dataStart, dataEnd);
        let xmlText = '';
        if (compression === 0) {
          xmlText = new TextDecoder().decode(compressedSlice);
        } else if (compression === 8 && typeof DecompressionStream !== 'undefined') {
          const ds = new DecompressionStream('deflate-raw');
          const stream = new Blob([compressedSlice]).stream().pipeThrough(ds);
          xmlText = await new Response(stream).text();
        }
        if (xmlText) {
          return xmlText
            .replace(/<\/w:p>/g, '\n')
            .replace(/<w:tab\/>/g, '\t')
            .replace(/<[^>]+>/g, '')
            .replace(/&amp;/g, '&')
            .replace(/&lt;/g, '<')
            .replace(/&gt;/g, '>')
            .replace(/&quot;/g, '"')
            .trim();
        }
      }

      if (compSize === 0 && (view.getUint16(offset + 6, true) & 0x08) !== 0) {
        break;
      }
      offset = dataEnd;
    }
  } catch {
    // Fallback below
  }

  const raw = await blob.text();
  const cleaned = raw.replace(/[^\x20-\x7E\n\r\t]/g, ' ').replace(/ {3,}/g, '\n').trim();
  return cleaned.slice(0, 25000) || 'Binary document preview unavailable.';
}
