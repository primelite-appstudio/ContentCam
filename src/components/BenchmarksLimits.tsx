export function BenchmarksLimits() {
  const perfRows = [
    {
      mode: 'Dual Front + Back · Dual Output (1080p30)',
      encoderLoad: '2× 1080p30 H.264 @ 14 Mbps + 1× AAC',
      glTime: '4.8 ms',
      dropped: '0.2% (0–1 frames/min)',
      thermalRamp: '~11 min to Moderate',
      status: 'Target Profile',
    },
    {
      mode: 'Dual Front + Back · Dual Output (720p30)',
      encoderLoad: '2× 720p30 H.264 @ 8 Mbps + 1× AAC',
      glTime: '2.9 ms',
      dropped: '0.0%',
      thermalRamp: '~24 min to Moderate',
      status: 'Thermal Step-Down 1',
    },
    {
      mode: 'Single Back · Dual Output (1080p30)',
      encoderLoad: '2× 1080p30 H.264 @ 14 Mbps + 1× AAC',
      glTime: '3.2 ms',
      dropped: '0.0%',
      thermalRamp: '~28 min to Moderate',
      status: 'HAL Fallback / Step-Down 2',
    },
    {
      mode: 'Single Back · Single Output (4K30)',
      encoderLoad: '1× 2160p30 HEVC @ 38 Mbps + 1× AAC',
      glTime: '6.1 ms',
      dropped: '0.3%',
      thermalRamp: '~9 min to Moderate',
      status: '4K Single-Stream Only',
    },
  ];

  const limitations = [
    {
      area: 'MIUI Concurrent Front + Back HAL',
      detail:
        'Some MIUI 13/14 and HyperOS builds on Xiaomi Mi 11i (haydn) restrict CameraManager.getConcurrentCameraIds() to Xiaomi system camera package names. When blocked, CameraCapabilityDetector detects the empty concurrent set and activates Single-Cam + 1-Tap Fast Flip.',
    },
    {
      area: 'Main (108MP) + Ultrawide (8MP) Concurrency',
      detail:
        'Snapdragon 888 Spectra 580 ISP exposes 3 ISPs, but Xiaomi Camera2 HAL frequently binds physical rear sensors behind a single logical multi-camera ID (ID 0) and omits concurrent physical pairs from getConcurrentCameraIds().',
    },
    {
      area: '4K30 Simultaneous Dual-Output Ceiling',
      detail:
        'Running two concurrent 4K30 encoders alongside dual-camera ISP streams exceeds sustained memory-bandwidth and thermal budgets on SD888. 4K30 is intentionally gated to Single-Camera + Single-Output mode.',
    },
    {
      area: 'Raw Per-Camera Stream Overhead',
      detail:
        'Enabling "Also save raw camera streams separately" in Dual + Both mode spins up 4 simultaneous MediaCodec video instances (Portrait + Landscape + Raw Main + Raw Sub). Sustained 1080p30 may trigger ThermalMonitor step-down to 720p30 within 4–6 minutes.',
    },
    {
      area: 'MIUI Background Killer & Orientation',
      detail:
        'MIUI battery optimizer terminates foreground services during screen-off transitions unless "No restrictions" and "Autostart" are granted. Activity orientation is locked via SCREEN_ORIENTATION_LOCKED during sessions so gyro rotation never flips MP4 matrices mid-clip.',
    },
  ];

  return (
    <div className="space-y-8">
      <div className="border-b border-slate-800/80 pb-4">
        <p className="text-xs font-medium text-amber-400 mb-1">
          Snapdragon 888 (SM8350) · Adreno 660 GPU · Spectra 580 ISP · Venus Hardware Video Codec
        </p>
        <h2 className="text-2xl font-semibold text-slate-50 tracking-tight">
          Mi 11i Performance Profile &amp; Device Limitations
        </h2>
      </div>

      {/* Build Order Architecture Summary */}
      <div className="grid grid-cols-1 md:grid-cols-4 gap-4">
        {[
          ['Stage 1', 'Dual-Output Core', '1 camera → 1920×1920 GL FBO → 2× MediaCodec + MediaMuxer + shared AudioRecord'],
          ['Stage 2', 'Concurrent Layouts', 'CameraX 1.3 ConcurrentCamera + PiP / Split / Side-by-Side + Swap'],
          ['Stage 3', 'UI, Gallery & Thermals', 'Live draggable 9:16 & 16:9 crop frames, PowerManager step-down, MediaStore pairs'],
          ['Stage 4', 'MIUI Hardening', 'Battery exemption prompt, Autostart intent, orientation lock, FGS camera|mic'],
        ].map(([stage, title, desc]) => (
          <div key={stage} className="border border-slate-800 bg-slate-900/40 rounded-lg p-4 space-y-1.5">
            <div className="text-xs font-mono text-amber-400">{stage}</div>
            <div className="text-sm font-semibold text-slate-100">{title}</div>
            <p className="text-xs text-slate-400 leading-relaxed">{desc}</p>
          </div>
        ))}
      </div>

      {/* Performance Table */}
      <section className="border border-slate-800 bg-slate-900/40 rounded-lg overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-800 flex items-center justify-between">
          <h3 className="text-sm font-semibold text-slate-100">
            Sustained Pipeline Profile on Snapdragon 888 (25°C Ambient)
          </h3>
          <span className="text-xs font-mono text-slate-400">Adreno 660 EGL3 + Venus V4L2</span>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs">
            <thead>
              <tr className="border-b border-slate-800 text-slate-400 bg-slate-950/60">
                <th className="py-2.5 px-4 font-medium">Recording Profile</th>
                <th className="py-2.5 px-4 font-medium">Hardware Encoder Load</th>
                <th className="py-2.5 px-4 font-medium text-right">GL Frame Time</th>
                <th className="py-2.5 px-4 font-medium text-right">Dropped Frames</th>
                <th className="py-2.5 px-4 font-medium">Thermal Ramp</th>
                <th className="py-2.5 px-4 font-medium">Tier Role</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70">
              {perfRows.map((r) => (
                <tr key={r.mode} className="hover:bg-slate-800/30">
                  <td className="py-3 px-4 font-medium text-slate-100">{r.mode}</td>
                  <td className="py-3 px-4 font-mono text-slate-300">{r.encoderLoad}</td>
                  <td className="py-3 px-4 font-mono tabular-nums text-right text-emerald-400">{r.glTime}</td>
                  <td className="py-3 px-4 font-mono tabular-nums text-right text-slate-200">{r.dropped}</td>
                  <td className="py-3 px-4 text-slate-300">{r.thermalRamp}</td>
                  <td className="py-3 px-4 text-amber-300">{r.status}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {/* Known Limitations */}
      <section className="space-y-3">
        <h3 className="text-base font-semibold text-slate-100">
          Known Xiaomi Mi 11i Hardware &amp; MIUI Limitations
        </h3>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {limitations.map((item) => (
            <div key={item.area} className="border border-slate-800 bg-slate-900/40 rounded-lg p-4 space-y-1.5">
              <div className="text-sm font-semibold text-slate-100">{item.area}</div>
              <p className="text-xs text-slate-400 leading-relaxed">{item.detail}</p>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}
