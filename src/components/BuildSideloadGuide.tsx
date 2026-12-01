import { useState } from 'react';
import { Check, Copy, Smartphone, Terminal, Wrench } from 'lucide-react';

function CopyBlock({ code }: { code: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <div className="relative border border-slate-800 bg-slate-950 rounded-md p-3.5 font-mono text-xs text-slate-200 overflow-x-auto">
      <button
        type="button"
        onClick={async () => {
          await navigator.clipboard.writeText(code);
          setCopied(true);
          window.setTimeout(() => setCopied(false), 1500);
        }}
        className="absolute right-2.5 top-2.5 inline-flex items-center gap-1 px-2 py-1 text-[11px] bg-slate-900 border border-slate-700 rounded hover:bg-slate-800"
      >
        {copied ? <Check className="w-3 h-3 text-emerald-400" /> : <Copy className="w-3 h-3" />}
        <span>{copied ? 'Copied' : 'Copy'}</span>
      </button>
      <pre className="pr-16 whitespace-pre">{code}</pre>
    </div>
  );
}

export function BuildSideloadGuide() {
  return (
    <div className="space-y-8">
      <div className="border-b border-slate-800/80 pb-4">
        <p className="text-xs font-medium text-amber-400 mb-1">
          Android Studio Koala / Ladybug · AGP 8.6.1 · JDK 17 · Xiaomi Mi 11i (haydn)
        </p>
        <h2 className="text-2xl font-semibold text-slate-50 tracking-tight">
          Signed Release APK Build &amp; Xiaomi Mi 11i Sideloading Guide
        </h2>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* Part 1: Signed Release APK in Android Studio */}
        <section className="border border-slate-800 bg-slate-900/40 rounded-lg p-5 space-y-4">
          <div className="flex items-center gap-2 text-slate-100 font-semibold">
            <Wrench className="w-4 h-4 text-amber-400" aria-hidden="true" />
            <h3>01. Build a Signed Release APK in Android Studio</h3>
          </div>

          <ol className="space-y-3 text-sm text-slate-300 list-decimal list-inside leading-relaxed">
            <li>
              Click <strong>Download Gradle ZIP</strong> in the top bar and extract{' '}
              <code className="font-mono text-xs text-amber-300">REA-ContentCam/</code> to your workspace.
            </li>
            <li>
              Open Android Studio → <strong>File &gt; Open</strong> → select the{' '}
              <code className="font-mono text-xs text-amber-300">REA-ContentCam</code> folder. Ensure{' '}
              <strong>Gradle JDK 17</strong> is selected under <em>Settings &gt; Build, Execution, Deployment &gt; Build Tools &gt; Gradle</em>.
            </li>
            <li>
              Wait for Gradle sync to resolve CameraX <code className="font-mono text-xs">1.3.4</code>, Compose BOM{' '}
              <code className="font-mono text-xs">2024.10.00</code>, and Media3 <code className="font-mono text-xs">1.4.1</code>.
            </li>
            <li>
              Open <strong>Build &gt; Generate Signed App Bundle / APK...</strong> → choose <strong>APK</strong> → <strong>Next</strong>.
            </li>
            <li>
              Click <strong>Create new...</strong> to generate <code className="font-mono text-xs">rea-release.jks</code>{' '}
              (set key alias <code className="font-mono text-xs">rea_key</code>, strong passwords, validity 25+ years).
            </li>
            <li>
              Select the <strong>release</strong> build variant (enables R8 minification &amp; resource shrinking), check{' '}
              <strong>V2 (Full APK Signature)</strong>, and click <strong>Create</strong>.
            </li>
          </ol>

          <div className="space-y-2 pt-2">
            <span className="text-xs font-medium text-slate-400 block">
              Optional: CLI Keystore + Release APK Build
            </span>
            <CopyBlock
              code={`keytool -genkeypair -v -keystore rea-release.jks \\
  -keyalg RSA -keysize 2048 -validity 10000 -alias rea_key

./gradlew assembleRelease`}
            />
          </div>
        </section>

        {/* Part 2: Sideload on Xiaomi Mi 11i */}
        <section className="border border-slate-800 bg-slate-900/40 rounded-lg p-5 space-y-4">
          <div className="flex items-center gap-2 text-slate-100 font-semibold">
            <Smartphone className="w-4 h-4 text-sky-400" aria-hidden="true" />
            <h3>02. Sideload onto Xiaomi Mi 11i (MIUI / HyperOS)</h3>
          </div>

          <ol className="space-y-3 text-sm text-slate-300 list-decimal list-inside leading-relaxed">
            <li>
              On the Mi 11i, open <strong>Settings &gt; About phone</strong> and tap <strong>MIUI version</strong>{' '}
              (or <strong>OS version</strong>) 7 times until <em>"You are now a developer!"</em> appears.
            </li>
            <li>
              Go to <strong>Settings &gt; Additional settings &gt; Developer options</strong> and enable:
              <ul className="list-disc list-inside pl-5 mt-1 space-y-1 text-slate-400 text-xs">
                <li><strong>USB debugging</strong></li>
                <li><strong>Install via USB</strong> (MIUI requires active Mi Account sign-in + SIM inserted)</li>
                <li><strong>USB debugging (Security settings)</strong> — prevents MIUI blocking ADB permission prompts</li>
              </ul>
            </li>
            <li>
              Connect the Mi 11i via USB-C, select <strong>File Transfer (MTP)</strong>, and tap <strong>Always allow from this computer</strong> on the RSA dialog.
            </li>
            <li>
              Verify device detection and install the signed APK via ADB:
            </li>
          </ol>

          <CopyBlock
            code={`adb devices
adb install -r app/release/app-release.apk
adb shell dumpsys media.camera | grep -i concurrent`}
          />

          <div className="border border-slate-800 bg-slate-950/70 rounded-md p-3 text-xs text-slate-300 space-y-1.5">
            <div className="flex items-center gap-1.5 font-medium text-amber-300">
              <Terminal className="w-3.5 h-3.5" aria-hidden="true" />
              <span>Post-Install MIUI Checklist (Critical for Long Recordings)</span>
            </div>
            <p className="text-slate-400">
              Open Settings inside REA ContentCam and tap <strong>Xiaomi Mi 11i / MIUI Battery &amp; Autostart Setup</strong>{' '}
              to switch Battery Saver to <strong>No restrictions</strong> and enable <strong>Autostart</strong>, preventing MIUI from killing the foreground service when the screen locks.
            </p>
          </div>
        </section>
      </div>
    </div>
  );
}
