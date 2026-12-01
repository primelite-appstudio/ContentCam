import { Download } from 'lucide-react';

export type WorkbenchTab = 'simulator' | 'source' | 'build' | 'benchmarks';

interface TopBarProps {
  activeTab: WorkbenchTab;
  onSelectTab: (tab: WorkbenchTab) => void;
  onDownloadZip: () => void;
  fileCount: number;
}

const NAV_ITEMS: { id: WorkbenchTab; label: string }[] = [
  { id: 'simulator', label: 'Pipeline Simulator' },
  { id: 'source', label: 'Gradle Source' },
  { id: 'build', label: 'Build & Sideload' },
  { id: 'benchmarks', label: 'Limits & Benchmarks' },
];

export function TopBar({ activeTab, onSelectTab, onDownloadZip, fileCount }: TopBarProps) {
  return (
    <header className="border-b border-slate-800/80 bg-slate-950/95 backdrop-blur-sm sticky top-0 z-30">
      <div className="max-w-7xl mx-auto px-6 h-16 flex items-center justify-between gap-8">
        {/* Zone 1: Single-line brand wordmark */}
        <button
          type="button"
          onClick={() => onSelectTab('simulator')}
          className="text-lg font-semibold tracking-tight text-slate-50 whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-amber-500 rounded"
        >
          REA ContentCam
        </button>

        {/* Zone 2: Clean single-line text navigation links */}
        <nav className="flex items-center gap-6 overflow-x-auto" aria-label="Primary navigation">
          {NAV_ITEMS.map((item) => {
            const isActive = activeTab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => onSelectTab(item.id)}
                className={`py-2 text-sm font-medium whitespace-nowrap shrink-0 transition-colors border-b-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-amber-500 ${
                  isActive
                    ? 'text-amber-400 border-amber-400'
                    : 'text-slate-400 border-transparent hover:text-slate-100'
                }`}
              >
                {item.label}
              </button>
            );
          })}
        </nav>

        {/* Zone 3: Single primary action */}
        <div className="shrink-0">
          <button
            type="button"
            onClick={onDownloadZip}
            className="inline-flex items-center gap-2 px-4 py-2 text-xs font-semibold text-slate-950 bg-amber-400 hover:bg-amber-300 rounded-md transition-colors whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-amber-300"
            title={`Download ${fileCount} Android project files`}
          >
            <Download className="w-3.5 h-3.5" aria-hidden="true" />
            <span>Download Gradle ZIP</span>
          </button>
        </div>
      </div>
    </header>
  );
}
