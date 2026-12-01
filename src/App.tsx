import { useState } from 'react';
import { TopBar, WorkbenchTab } from './components/TopBar';
import { PipelineSimulator } from './components/PipelineSimulator';
import { SourceExplorer } from './components/SourceExplorer';
import { BuildSideloadGuide } from './components/BuildSideloadGuide';
import { BenchmarksLimits } from './components/BenchmarksLimits';
import { ANDROID_PROJECT_FILES } from './utils/androidFiles';
import { buildZipBlob } from './utils/zipBuilder';

export default function App() {
  const [activeTab, setActiveTab] = useState<WorkbenchTab>('simulator');

  const handleDownloadZip = () => {
    const blob = buildZipBlob(
      ANDROID_PROJECT_FILES.map((file) => ({
        path: `REA-ContentCam/${file.path}`,
        content: file.content,
      }))
    );
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'REA-ContentCam-Android.zip';
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 flex flex-col">
      <TopBar
        activeTab={activeTab}
        onSelectTab={setActiveTab}
        onDownloadZip={handleDownloadZip}
        fileCount={ANDROID_PROJECT_FILES.length}
      />

      <main className="flex-1 max-w-7xl w-full mx-auto px-6 py-8">
        {activeTab === 'simulator' && <PipelineSimulator />}
        {activeTab === 'source' && <SourceExplorer files={ANDROID_PROJECT_FILES} />}
        {activeTab === 'build' && <BuildSideloadGuide />}
        {activeTab === 'benchmarks' && <BenchmarksLimits />}
      </main>
    </div>
  );
}
