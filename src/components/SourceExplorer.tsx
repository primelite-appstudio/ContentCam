import { useMemo, useState } from 'react';
import { Check, Copy, FileCode2, Search } from 'lucide-react';
import { ProjectSourceFile } from '../utils/androidFiles';

interface SourceExplorerProps {
  files: ProjectSourceFile[];
}

const CATEGORIES: Array<'All' | ProjectSourceFile['category']> = [
  'All',
  'Gradle & Manifest',
  'GL & Encoders',
  'Camera, Thermal & MIUI',
  'Compose UI & Service',
  'Resources',
];

export function SourceExplorer({ files }: SourceExplorerProps) {
  const [selectedPath, setSelectedPath] = useState<string>(
    files.find((f) => f.path.endsWith('GlCompositorEngine.kt'))?.path ?? files[0]?.path ?? ''
  );
  const [category, setCategory] = useState<'All' | ProjectSourceFile['category']>('All');
  const [query, setQuery] = useState('');
  const [copied, setCopied] = useState(false);

  const filteredFiles = useMemo(() => {
    const q = query.trim().toLowerCase();
    return files.filter((f) => {
      if (category !== 'All' && f.category !== category) return false;
      if (!q) return true;
      return f.path.toLowerCase().includes(q) || f.content.toLowerCase().includes(q);
    });
  }, [files, category, query]);

  const activeFile = useMemo(
    () => files.find((f) => f.path === selectedPath) ?? filteredFiles[0] ?? null,
    [files, selectedPath, filteredFiles]
  );

  const handleCopy = async () => {
    if (!activeFile) return;
    await navigator.clipboard.writeText(activeFile.content);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1600);
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-col md:flex-row md:items-end justify-between gap-4 border-b border-slate-800/80 pb-4">
        <div>
          <p className="text-xs font-medium text-amber-400 mb-1">
            Kotlin 2.0 · Jetpack Compose · CameraX 1.3.4 · OpenGL ES 3.0 · MediaCodec
          </p>
          <h2 className="text-2xl font-semibold text-slate-50 tracking-tight">
            Complete Android Gradle Project ({files.length} files)
          </h2>
        </div>

        <div className="relative w-full md:w-72">
          <Search className="w-4 h-4 text-slate-500 absolute left-3 top-1/2 -translate-y-1/2" aria-hidden="true" />
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Filter files or symbols..."
            className="w-full bg-slate-900 border border-slate-800 rounded-md pl-9 pr-3 py-1.5 text-sm text-slate-100 placeholder:text-slate-500 focus:outline-none focus:border-amber-400"
          />
        </div>
      </div>

      {/* Category filter row */}
      <div className="flex flex-wrap gap-1.5">
        {CATEGORIES.map((cat) => (
          <button
            key={cat}
            type="button"
            onClick={() => setCategory(cat)}
            className={`px-3 py-1.5 text-xs font-medium rounded-md border transition-colors whitespace-nowrap ${
              category === cat
                ? 'bg-slate-800 border-amber-400 text-amber-300'
                : 'border-slate-800 text-slate-400 hover:text-slate-200'
            }`}
          >
            {cat}
          </button>
        ))}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
        {/* File Tree */}
        <aside className="lg:col-span-4 border border-slate-800 bg-slate-900/40 rounded-lg divide-y divide-slate-800/60 max-h-[680px] overflow-y-auto">
          {filteredFiles.length === 0 ? (
            <div className="p-6 text-sm text-slate-500 text-center">No matching project files.</div>
          ) : (
            filteredFiles.map((file) => {
              const isSelected = activeFile?.path === file.path;
              return (
                <button
                  key={file.path}
                  type="button"
                  onClick={() => setSelectedPath(file.path)}
                  className={`w-full text-left px-3.5 py-2.5 flex items-start gap-2.5 transition-colors ${
                    isSelected ? 'bg-slate-800/90 text-amber-300' : 'text-slate-300 hover:bg-slate-900'
                  }`}
                >
                  <FileCode2 className="w-4 h-4 mt-0.5 shrink-0 text-slate-500" aria-hidden="true" />
                  <div className="min-w-0">
                    <div className="text-xs font-medium truncate">{file.name}</div>
                    <div className="text-[11px] font-mono text-slate-500 truncate">{file.path}</div>
                  </div>
                </button>
              );
            })
          )}
        </aside>

        {/* Code Viewer */}
        <div className="lg:col-span-8 border border-slate-800 bg-slate-900/50 rounded-lg overflow-hidden">
          {activeFile ? (
            <>
              <div className="flex items-center justify-between gap-4 px-4 py-2.5 border-b border-slate-800 bg-slate-950/60">
                <div className="text-xs font-mono text-slate-300 truncate">
                  REA-ContentCam/{activeFile.path}
                </div>
                <button
                  type="button"
                  onClick={handleCopy}
                  className="inline-flex items-center gap-1.5 px-2.5 py-1 text-xs font-medium text-slate-200 border border-slate-700 rounded hover:bg-slate-800 shrink-0"
                >
                  {copied ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                  <span>{copied ? 'Copied' : 'Copy'}</span>
                </button>
              </div>
              <pre className="p-4 text-xs font-mono leading-relaxed text-slate-200 overflow-x-auto max-h-[632px] overflow-y-auto tabular-nums">
                <code>{activeFile.content}</code>
              </pre>
            </>
          ) : (
            <div className="p-8 text-sm text-slate-500">Select a file to inspect its implementation.</div>
          )}
        </div>
      </div>
    </div>
  );
}
