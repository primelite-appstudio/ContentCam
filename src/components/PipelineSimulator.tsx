import React, { useEffect, useRef, useState } from 'react';
import {
  ArrowLeftRight,
  CircleDot,
  Flame,
  Grid3X3,
  Lock,
  LockOpen,
  Pause,
  Play,
  RotateCcw,
  Square,
  Video,
} from 'lucide-react';

type CameraMode = 'SINGLE_BACK' | 'SINGLE_FRONT' | 'DUAL_FRONT_BACK' | 'DUAL_BACK_ULTRAWIDE';
type DualLayout = 'PIP' | 'TOP_BOTTOM' | 'SIDE_BY_SIDE';
type OutputMode = 'PORTRAIT' | 'LANDSCAPE' | 'BOTH';
type ThermalLevel = 'NOMINAL' | 'WARM' | 'MODERATE' | 'SEVERE';

interface ProfileSpec {
  id: string;
  label: string;
  resPortrait: string;
  resLandscape: string;
  fps: number;
  bitrateMbps: number;
  allowsDualCam: boolean;
  allowsDualOutput: boolean;
}

const PROFILES: Record<string, ProfileSpec> = {
  '1080_DUAL_DUAL': {
    id: '1080_DUAL_DUAL',
    label: '1080p30 Dual-Cam + Dual-Output',
    resPortrait: '1080×1920',
    resLandscape: '1920×1080',
    fps: 30,
    bitrateMbps: 14,
    allowsDualCam: true,
    allowsDualOutput: true,
  },
  '720_DUAL_DUAL': {
    id: '720_DUAL_DUAL',
    label: '720p30 Dual-Cam + Dual-Output',
    resPortrait: '720×1280',
    resLandscape: '1280×720',
    fps: 30,
    bitrateMbps: 8,
    allowsDualCam: true,
    allowsDualOutput: true,
  },
  '1080_SINGLE_DUAL': {
    id: '1080_SINGLE_DUAL',
    label: '1080p30 Single-Cam + Dual-Output',
    resPortrait: '1080×1920',
    resLandscape: '1920×1080',
    fps: 30,
    bitrateMbps: 14,
    allowsDualCam: false,
    allowsDualOutput: true,
  },
  '1080_SINGLE_SINGLE': {
    id: '1080_SINGLE_SINGLE',
    label: '1080p30 Single-Cam + Single-Output',
    resPortrait: '1080×1920',
    resLandscape: '1920×1080',
    fps: 30,
    bitrateMbps: 12,
    allowsDualCam: false,
    allowsDualOutput: false,
  },
  '4K_SINGLE_SINGLE': {
    id: '4K_SINGLE_SINGLE',
    label: '4K30 Single-Cam + Single-Output',
    resPortrait: '2160×3840',
    resLandscape: '3840×2160',
    fps: 30,
    bitrateMbps: 38,
    allowsDualCam: false,
    allowsDualOutput: false,
  },
};

export function PipelineSimulator() {
  const masterCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const portraitCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const landscapeCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const backFeedRef = useRef<HTMLCanvasElement | null>(null);
  const frontFeedRef = useRef<HTMLCanvasElement | null>(null);

  const [cameraMode, setCameraMode] = useState<CameraMode>('DUAL_FRONT_BACK');
  const [dualLayout, setDualLayout] = useState<DualLayout>('PIP');
  const [swapCameras, setSwapCameras] = useState(false);
  const [outputMode, setOutputMode] = useState<OutputMode>('BOTH');
  const [portraitBiasX, setPortraitBiasX] = useState(0); // -1..1
  const [landscapeBiasY, setLandscapeBiasY] = useState(0); // -1..1
  const [pipRect, setPipRect] = useState({ x: 0.62, y: 0.05, w: 0.33, h: 0.33 });

  const [showGrid, setShowGrid] = useState(true);
  const [orientationLocked, setOrientationLocked] = useState(true);
  const [isRecording, setIsRecording] = useState(false);
  const [isPaused, setIsPaused] = useState(false);
  const [elapsedSec, setElapsedSec] = useState(0);
  const [thermal, setThermal] = useState<ThermalLevel>('NOMINAL');
  const [miuiHalBlocksConcurrent, setMiuiHalBlocksConcurrent] = useState(false);
  const [allow4k, setAllow4k] = useState(false);
  const [dragMode, setDragMode] = useState<'none' | 'pip' | 'portrait' | 'landscape'>('none');
  const lastPointerRef = useRef<{ x: number; y: number } | null>(null);

  const isDual = cameraMode === 'DUAL_FRONT_BACK' || cameraMode === 'DUAL_BACK_ULTRAWIDE';

  // Compute active profile tier from thermal + HAL fallback rules
  const activeProfile: ProfileSpec = (() => {
    if (miuiHalBlocksConcurrent || !isDual) {
      if (allow4k && outputMode !== 'BOTH' && thermal === 'NOMINAL') {
        return PROFILES['4K_SINGLE_SINGLE'];
      }
      if (thermal === 'SEVERE') return PROFILES['1080_SINGLE_SINGLE'];
      return outputMode === 'BOTH' ? PROFILES['1080_SINGLE_DUAL'] : PROFILES['1080_SINGLE_SINGLE'];
    }
    if (thermal === 'SEVERE') return PROFILES['1080_SINGLE_DUAL'];
    if (thermal === 'MODERATE' || thermal === 'WARM') return PROFILES['720_DUAL_DUAL'];
    return PROFILES['1080_DUAL_DUAL'];
  })();

  const effectiveIsDual = !miuiHalBlocksConcurrent && isDual && activeProfile.allowsDualCam;
  const effectiveOutputMode: OutputMode =
    !activeProfile.allowsDualOutput && outputMode === 'BOTH' ? 'PORTRAIT' : outputMode;

  useEffect(() => {
    if (!isRecording || isPaused) return;
    const id = window.setInterval(() => setElapsedSec((s) => s + 1), 1000);
    return () => window.clearInterval(id);
  }, [isRecording, isPaused]);

  // Animation loop simulating GlCompositorEngine:
  // 1) Draw synthetic camera OES textures
  // 2) Composite active layout ONCE into master 1:1 FBO canvas
  // 3) Blit twice into 9:16 Portrait & 16:9 Landscape encoder surfaces
  useEffect(() => {
    const backFeed = document.createElement('canvas');
    backFeed.width = 640;
    backFeed.height = 640;
    backFeedRef.current = backFeed;

    const frontFeed = document.createElement('canvas');
    frontFeed.width = 640;
    frontFeed.height = 640;
    frontFeedRef.current = frontFeed;

    let raf = 0;
    const start = performance.now();

    const drawSyntheticCamera = (
      ctx: CanvasRenderingContext2D,
      w: number,
      h: number,
      t: number,
      kind: 'back' | 'front' | 'uw'
    ) => {
      const grad = ctx.createLinearGradient(0, 0, w, h);
      if (kind === 'back') {
        grad.addColorStop(0, '#0f172a');
        grad.addColorStop(0.55, '#1e293b');
        grad.addColorStop(1, '#334155');
      } else if (kind === 'uw') {
        grad.addColorStop(0, '#091a24');
        grad.addColorStop(1, '#1e3a4c');
      } else {
        grad.addColorStop(0, '#27172b');
        grad.addColorStop(1, '#111827');
      }
      ctx.fillStyle = grad;
      ctx.fillRect(0, 0, w, h);

      // Perspective horizon / studio grid
      ctx.strokeStyle = 'rgba(255,255,255,0.08)';
      ctx.lineWidth = 1;
      for (let i = 0; i <= 8; i++) {
        const y = (h / 8) * i;
        ctx.beginPath();
        ctx.moveTo(0, y);
        ctx.lineTo(w, y);
        ctx.stroke();
      }

      if (kind === 'back' || kind === 'uw') {
        const cx = w * 0.5 + Math.sin(t * 0.9) * (w * 0.22);
        const cy = h * 0.48 + Math.cos(t * 0.6) * (h * 0.12);
        const scale = kind === 'uw' ? 0.65 : 1;

        ctx.fillStyle = kind === 'uw' ? '#38bdf8' : '#f59e0b';
        ctx.beginPath();
        ctx.arc(cx, cy, 52 * scale, 0, Math.PI * 2);
        ctx.fill();

        ctx.fillStyle = 'rgba(255,255,255,0.9)';
        ctx.font = '600 18px "JetBrains Mono", monospace';
        ctx.fillText(kind === 'uw' ? 'BACK 0.6x UW' : 'BACK 1x 108MP', 20, 34);
      } else {
        const fx = w * 0.5 + Math.cos(t * 1.1) * (w * 0.12);
        const fy = h * 0.52;
        ctx.fillStyle = '#e2e8f0';
        ctx.beginPath();
        ctx.arc(fx, fy - 42, 46, 0, Math.PI * 2);
        ctx.fill();
        ctx.beginPath();
        ctx.roundRect(fx - 64, fy + 18, 128, 130, 36);
        ctx.fill();

        ctx.fillStyle = 'rgba(255,255,255,0.9)';
        ctx.font = '600 18px "JetBrains Mono", monospace';
        ctx.fillText('FRONT 20MP', 20, 34);
      }
    };

    const renderLoop = (now: number) => {
      const t = (now - start) / 1000;
      const bCtx = backFeed.getContext('2d');
      const fCtx = frontFeed.getContext('2d');
      const mCanvas = masterCanvasRef.current;
      const pCanvas = portraitCanvasRef.current;
      const lCanvas = landscapeCanvasRef.current;

      if (bCtx && fCtx && mCanvas) {
        drawSyntheticCamera(
          bCtx,
          backFeed.width,
          backFeed.height,
          t,
          cameraMode === 'SINGLE_FRONT' ? 'front' : 'back'
        );
        drawSyntheticCamera(
          fCtx,
          frontFeed.width,
          frontFeed.height,
          t,
          cameraMode === 'DUAL_BACK_ULTRAWIDE' ? 'uw' : 'front'
        );

        const mCtx = mCanvas.getContext('2d');
        if (mCtx) {
          const S = mCanvas.width;
          mCtx.clearRect(0, 0, S, S);

          const mainSrc = swapCameras && effectiveIsDual ? frontFeed : backFeed;
          const subSrc = swapCameras ? backFeed : frontFeed;

          if (!effectiveIsDual) {
            mCtx.drawImage(mainSrc, 0, 0, S, S);
          } else if (dualLayout === 'PIP') {
            mCtx.drawImage(mainSrc, 0, 0, S, S);
            const px = pipRect.x * S;
            const py = pipRect.y * S;
            const pw = pipRect.w * S;
            const ph = pipRect.h * S;

            mCtx.save();
            mCtx.beginPath();
            mCtx.roundRect(px, py, pw, ph, 14);
            mCtx.clip();
            mCtx.drawImage(subSrc, px, py, pw, ph);
            mCtx.restore();

            mCtx.strokeStyle = 'rgba(255,255,255,0.9)';
            mCtx.lineWidth = 2.5;
            mCtx.beginPath();
            mCtx.roundRect(px, py, pw, ph, 14);
            mCtx.stroke();
          } else if (dualLayout === 'TOP_BOTTOM') {
            mCtx.drawImage(mainSrc, 0, mainSrc.height * 0.25, mainSrc.width, mainSrc.height * 0.5, 0, 0, S, S / 2);
            mCtx.drawImage(subSrc, 0, subSrc.height * 0.25, subSrc.width, subSrc.height * 0.5, 0, S / 2, S, S / 2);
          } else {
            mCtx.drawImage(mainSrc, mainSrc.width * 0.25, 0, mainSrc.width * 0.5, mainSrc.height, 0, 0, S / 2, S);
            mCtx.drawImage(subSrc, subSrc.width * 0.25, 0, subSrc.width, subSrc.height, S / 2, 0, S / 2, S);
          }

          // Blit master FBO -> Portrait 9:16 encoder canvas BEFORE drawing HUD overlays
          if (pCanvas && (effectiveOutputMode === 'PORTRAIT' || effectiveOutputMode === 'BOTH')) {
            const pCtx = pCanvas.getContext('2d');
            if (pCtx) {
              const cropW = S * (9 / 16);
              const sx = (S - cropW) * 0.5 * (1 + portraitBiasX);
              pCtx.clearRect(0, 0, pCanvas.width, pCanvas.height);
              pCtx.drawImage(mCanvas, sx, 0, cropW, S, 0, 0, pCanvas.width, pCanvas.height);
            }
          }

          // Blit master FBO -> Landscape 16:9 encoder canvas BEFORE drawing HUD overlays
          if (lCanvas && (effectiveOutputMode === 'LANDSCAPE' || effectiveOutputMode === 'BOTH')) {
            const lCtx = lCanvas.getContext('2d');
            if (lCtx) {
              const cropH = S * (9 / 16);
              const sy = (S - cropH) * 0.5 * (1 + landscapeBiasY);
              lCtx.clearRect(0, 0, lCanvas.width, lCanvas.height);
              lCtx.drawImage(mCanvas, 0, sy, S, cropH, 0, 0, lCanvas.width, lCanvas.height);
            }
          }

          // Draw Rule-of-Thirds & live crop guides onto Master Viewfinder
          if (showGrid) {
            mCtx.strokeStyle = 'rgba(255,255,255,0.16)';
            mCtx.lineWidth = 1;
            for (let i = 1; i <= 2; i++) {
              const p = (S / 3) * i;
              mCtx.beginPath();
              mCtx.moveTo(p, 0);
              mCtx.lineTo(p, S);
              mCtx.stroke();
              mCtx.beginPath();
              mCtx.moveTo(0, p);
              mCtx.lineTo(S, p);
              mCtx.stroke();
            }
          }

          if (effectiveOutputMode === 'PORTRAIT' || effectiveOutputMode === 'BOTH') {
            const pw = S * (9 / 16);
            const px = (S - pw) * 0.5 * (1 + portraitBiasX);
            mCtx.strokeStyle = '#f59e0b';
            mCtx.lineWidth = 2.5;
            mCtx.strokeRect(px + 1, 1, pw - 2, S - 2);
          }

          if (effectiveOutputMode === 'LANDSCAPE' || effectiveOutputMode === 'BOTH') {
            const lh = S * (9 / 16);
            const ly = (S - lh) * 0.5 * (1 + landscapeBiasY);
            mCtx.save();
            mCtx.setLineDash([8, 6]);
            mCtx.strokeStyle = '#38bdf8';
            mCtx.lineWidth = 2.5;
            mCtx.strokeRect(1, ly + 1, S - 2, lh - 2);
            mCtx.restore();
          }
        }
      }

      raf = requestAnimationFrame(renderLoop);
    };

    raf = requestAnimationFrame(renderLoop);
    return () => cancelAnimationFrame(raf);
  }, [
    cameraMode,
    dualLayout,
    swapCameras,
    effectiveIsDual,
    effectiveOutputMode,
    portraitBiasX,
    landscapeBiasY,
    pipRect,
    showGrid,
  ]);

  const handlePointerDown = (e: React.PointerEvent<HTMLCanvasElement>) => {
    const canvas = masterCanvasRef.current;
    if (!canvas) return;
    const rect = canvas.getBoundingClientRect();
    const nx = (e.clientX - rect.left) / rect.width;
    const ny = (e.clientY - rect.top) / rect.height;
    lastPointerRef.current = { x: nx, y: ny };

    if (
      effectiveIsDual &&
      dualLayout === 'PIP' &&
      nx >= pipRect.x &&
      nx <= pipRect.x + pipRect.w &&
      ny >= pipRect.y &&
      ny <= pipRect.y + pipRect.h
    ) {
      setDragMode('pip');
    } else if (effectiveOutputMode === 'PORTRAIT') {
      setDragMode('portrait');
    } else if (effectiveOutputMode === 'LANDSCAPE') {
      setDragMode('landscape');
    } else {
      // In BOTH mode, allow dragging Portrait horizontally or Landscape vertically
      setDragMode('portrait');
    }
    e.currentTarget.setPointerCapture(e.pointerId);
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLCanvasElement>) => {
    if (dragMode === 'none' || !lastPointerRef.current || !masterCanvasRef.current) return;
    const rect = masterCanvasRef.current.getBoundingClientRect();
    const nx = (e.clientX - rect.left) / rect.width;
    const ny = (e.clientY - rect.top) / rect.height;
    const dx = nx - lastPointerRef.current.x;
    const dy = ny - lastPointerRef.current.y;
    lastPointerRef.current = { x: nx, y: ny };

    if (dragMode === 'pip') {
      setPipRect((prev) => ({
        ...prev,
        x: Math.max(0.02, Math.min(0.98 - prev.w, prev.x + dx)),
        y: Math.max(0.02, Math.min(0.98 - prev.h, prev.y + dy)),
      }));
    } else if (Math.abs(dx) >= Math.abs(dy) && effectiveOutputMode !== 'LANDSCAPE') {
      setPortraitBiasX((b) => Math.max(-1, Math.min(1, b + dx * 2.2)));
    } else if (effectiveOutputMode !== 'PORTRAIT') {
      setLandscapeBiasY((b) => Math.max(-1, Math.min(1, b + dy * 2.2)));
    }
  };

  const handlePointerUp = () => {
    setDragMode('none');
    lastPointerRef.current = null;
  };

  const formatTime = (sec: number) => {
    const m = String(Math.floor(sec / 60)).padStart(2, '0');
    const s = String(sec % 60).padStart(2, '0');
    return `${m}:${s}`;
  };

  return (
    <div className="space-y-6">
      {/* Intro & Hardware Context Row */}
      <div className="flex flex-col lg:flex-row lg:items-end justify-between gap-4 border-b border-slate-800/80 pb-5">
        <div>
          <p className="text-xs font-medium text-amber-400 mb-1">
            Xiaomi Mi 11i · Snapdragon 888 · OpenGL ES 3.0 + Dual MediaCodec
          </p>
          <h1 className="text-2xl sm:text-3xl font-semibold text-slate-50 tracking-tight text-balance">
            Dual-Camera &amp; Simultaneous 9:16 / 16:9 Compositor Simulator
          </h1>
        </div>
        <div className="flex items-center gap-6 text-xs font-mono tabular-nums text-slate-400">
          <span>Active Tier: <strong className="text-slate-100">{activeProfile.label}</strong></span>
          <span>Bitrate: <strong className="text-slate-100">{activeProfile.bitrateMbps} Mbps/stream</strong></span>
        </div>
      </div>

      {/* Warning banner when HAL or Thermal fallback activates */}
      {(miuiHalBlocksConcurrent || thermal === 'MODERATE' || thermal === 'SEVERE') && (
        <div className="border border-amber-500/40 bg-amber-950/30 rounded-lg px-4 py-3 text-sm text-amber-200 flex items-center justify-between gap-4">
          <span>
            {miuiHalBlocksConcurrent
              ? 'MIUI Camera2 HAL simulation: Concurrent front + back streams unavailable to third-party apps. Automatically stepped down to single camera with fast lens flip.'
              : `Thermal safeguard (${thermal}): Automatically stepped down to ${activeProfile.label} before Adreno 660 throttling occurs.`}
          </span>
          <button
            type="button"
            onClick={() => {
              setMiuiHalBlocksConcurrent(false);
              setThermal('NOMINAL');
            }}
            className="text-xs font-medium text-amber-300 hover:text-amber-100 whitespace-nowrap shrink-0 underline"
          >
            Reset Simulation
          </button>
        </div>
      )}

      {/* Main Workspace Grid: Left Viewfinder + Right Encoder Previews & Controls */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        {/* Left: Master 1:1 GL Composition Viewfinder */}
        <div className="lg:col-span-5 border border-slate-800 bg-slate-900/50 rounded-lg p-4 space-y-3">
          <div className="flex items-center justify-between text-xs text-slate-400">
            <span>Master FBO Viewfinder (Drag PiP, 9:16 X, or 16:9 Y)</span>
            <span className="font-mono tabular-nums text-slate-200">
              {isRecording ? (isPaused ? `PAUSED ${formatTime(elapsedSec)}` : `REC ${formatTime(elapsedSec)}`) : 'STANDBY'}
            </span>
          </div>

          <div className="relative aspect-square w-full bg-black rounded overflow-hidden border border-slate-800">
            <canvas
              ref={masterCanvasRef}
              width={480}
              height={480}
              onPointerDown={handlePointerDown}
              onPointerMove={handlePointerMove}
              onPointerUp={handlePointerUp}
              className="w-full h-full cursor-grab active:cursor-grabbing touch-none block"
            />
          </div>

          {/* Interactive Framing Sliders */}
          <div className="grid grid-cols-2 gap-4 pt-1 text-xs">
            <label className="space-y-1 block">
              <div className="flex justify-between text-amber-300 font-mono tabular-nums">
                <span>9:16 Horizontal Crop</span>
                <span>{(portraitBiasX * 100).toFixed(0)}%</span>
              </div>
              <input
                type="range"
                min={-1}
                max={1}
                step={0.02}
                value={portraitBiasX}
                onChange={(e) => setPortraitBiasX(parseFloat(e.target.value))}
                className="w-full accent-amber-400"
              />
            </label>
            <label className="space-y-1 block">
              <div className="flex justify-between text-sky-300 font-mono tabular-nums">
                <span>16:9 Vertical Crop</span>
                <span>{(landscapeBiasY * 100).toFixed(0)}%</span>
              </div>
              <input
                type="range"
                min={-1}
                max={1}
                step={0.02}
                value={landscapeBiasY}
                onChange={(e) => setLandscapeBiasY(parseFloat(e.target.value))}
                className="w-full accent-sky-400"
              />
            </label>
          </div>
        </div>

        {/* Middle: Live Encoder Output Previews (9:16 + 16:9) */}
        <div className="lg:col-span-4 border border-slate-800 bg-slate-900/50 rounded-lg p-4 space-y-4">
          <div className="flex items-center justify-between text-xs text-slate-400">
            <span>Simultaneous MediaCodec Outputs</span>
            <span className="font-mono tabular-nums">Shared AudioRecord 48kHz</span>
          </div>

          <div className="grid grid-cols-2 gap-3 items-center">
            {/* Portrait 9:16 output */}
            <div className="space-y-1.5">
              <div className="flex items-center justify-between text-xs">
                <span className="text-amber-400 font-medium">9:16 Portrait</span>
                <span className="font-mono tabular-nums text-slate-400">{activeProfile.resPortrait}</span>
              </div>
              <div className="aspect-[9/16] w-full bg-black rounded border border-amber-500/40 overflow-hidden flex items-center justify-center">
                {effectiveOutputMode === 'LANDSCAPE' ? (
                  <span className="text-xs text-slate-600 px-2 text-center">Disabled in Landscape-only mode</span>
                ) : (
                  <canvas ref={portraitCanvasRef} width={270} height={480} className="w-full h-full block" />
                )}
              </div>
            </div>

            {/* Landscape 16:9 output */}
            <div className="space-y-1.5">
              <div className="flex items-center justify-between text-xs">
                <span className="text-sky-400 font-medium">16:9 Landscape</span>
                <span className="font-mono tabular-nums text-slate-400">{activeProfile.resLandscape}</span>
              </div>
              <div className="aspect-[16/9] w-full bg-black rounded border border-sky-500/40 overflow-hidden flex items-center justify-center">
                {effectiveOutputMode === 'PORTRAIT' ? (
                  <span className="text-xs text-slate-600 px-2 text-center">Disabled in Portrait-only mode</span>
                ) : (
                  <canvas ref={landscapeCanvasRef} width={384} height={216} className="w-full h-full block" />
                )}
              </div>
              <p className="text-[11px] font-mono text-slate-500 pt-2">
                {effectiveOutputMode !== 'LANDSCAPE' && 'REA_20261201_1430_portrait.mp4'}
                {effectiveOutputMode === 'BOTH' && <br />}
                {effectiveOutputMode !== 'PORTRAIT' && 'REA_20261201_1430_landscape.mp4'}
              </p>
            </div>
          </div>
        </div>

        {/* Right: Hardware & Layout Controls */}
        <div className="lg:col-span-3 border border-slate-800 bg-slate-900/50 rounded-lg p-4 space-y-4">
          {/* Record / Pause / Utility Row */}
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => {
                if (isRecording) {
                  setIsRecording(false);
                  setIsPaused(false);
                  setElapsedSec(0);
                } else {
                  setIsRecording(true);
                  setIsPaused(false);
                }
              }}
              className={`flex-1 inline-flex items-center justify-center gap-2 py-2 px-3 rounded-md text-xs font-semibold transition-colors ${
                isRecording
                  ? 'bg-red-600 hover:bg-red-500 text-white'
                  : 'bg-red-500 hover:bg-red-400 text-white'
              }`}
            >
              {isRecording ? <Square className="w-3.5 h-3.5" /> : <CircleDot className="w-3.5 h-3.5" />}
              <span>{isRecording ? 'Stop Recording' : 'Start Recording'}</span>
            </button>

            {isRecording && (
              <button
                type="button"
                onClick={() => setIsPaused((p) => !p)}
                className="p-2 rounded-md border border-slate-700 hover:bg-slate-800 text-slate-200"
                title={isPaused ? 'Resume' : 'Pause'}
              >
                {isPaused ? <Play className="w-4 h-4" /> : <Pause className="w-4 h-4" />}
              </button>
            )}
          </div>

          {/* Camera Mode */}
          <div className="space-y-1.5">
            <span className="text-xs font-medium text-slate-400 block">Camera Mode</span>
            <div className="grid grid-cols-2 gap-1.5">
              {(
                [
                  ['SINGLE_BACK', 'Single Back'],
                  ['SINGLE_FRONT', 'Single Front'],
                  ['DUAL_FRONT_BACK', 'Front + Back'],
                  ['DUAL_BACK_ULTRAWIDE', 'Main + UW'],
                ] as const
              ).map(([id, label]) => (
                <button
                  key={id}
                  type="button"
                  onClick={() => setCameraMode(id)}
                  className={`px-2.5 py-1.5 text-xs rounded border text-left transition-colors ${
                    cameraMode === id
                      ? 'bg-slate-800 border-amber-400 text-amber-300 font-medium'
                      : 'border-slate-800 text-slate-400 hover:text-slate-200'
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>

          {/* Dual Layout */}
          <div className="space-y-1.5">
            <div className="flex items-center justify-between">
              <span className="text-xs font-medium text-slate-400">Dual-Camera Layout</span>
              <button
                type="button"
                onClick={() => setSwapCameras((s) => !s)}
                disabled={!effectiveIsDual}
                className="inline-flex items-center gap-1 text-xs text-amber-400 hover:text-amber-300 disabled:opacity-40"
              >
                <ArrowLeftRight className="w-3 h-3" />
                <span>Swap</span>
              </button>
            </div>
            <div className="grid grid-cols-3 gap-1.5">
              {(
                [
                  ['PIP', 'PiP'],
                  ['TOP_BOTTOM', 'Top / Bot'],
                  ['SIDE_BY_SIDE', 'Side / Side'],
                ] as const
              ).map(([id, label]) => (
                <button
                  key={id}
                  type="button"
                  disabled={!effectiveIsDual}
                  onClick={() => setDualLayout(id)}
                  className={`px-2 py-1.5 text-xs rounded border transition-colors disabled:opacity-40 ${
                    dualLayout === id && effectiveIsDual
                      ? 'bg-slate-800 border-amber-400 text-amber-300 font-medium'
                      : 'border-slate-800 text-slate-400 hover:text-slate-200'
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>
            {effectiveIsDual && dualLayout === 'PIP' && (
              <label className="flex items-center justify-between gap-2 text-xs text-slate-400 pt-1">
                <span>PiP Size</span>
                <input
                  type="range"
                  min={0.2}
                  max={0.48}
                  step={0.01}
                  value={pipRect.w}
                  onChange={(e) => {
                    const size = parseFloat(e.target.value);
                    setPipRect((p) => ({
                      ...p,
                      w: size,
                      h: size,
                      x: Math.min(p.x, 0.98 - size),
                      y: Math.min(p.y, 0.98 - size),
                    }));
                  }}
                  className="w-28 accent-amber-400"
                />
              </label>
            )}
          </div>

          {/* Output Mode */}
          <div className="space-y-1.5">
            <span className="text-xs font-medium text-slate-400 block">Output Files</span>
            <div className="grid grid-cols-3 gap-1.5">
              {(
                [
                  ['PORTRAIT', '9:16'],
                  ['LANDSCAPE', '16:9'],
                  ['BOTH', 'Both'],
                ] as const
              ).map(([id, label]) => (
                <button
                  key={id}
                  type="button"
                  onClick={() => setOutputMode(id)}
                  className={`px-2 py-1.5 text-xs rounded border transition-colors ${
                    outputMode === id
                      ? 'bg-slate-800 border-sky-400 text-sky-300 font-medium'
                      : 'border-slate-800 text-slate-400 hover:text-slate-200'
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>

          {/* Thermal & Fallback Toggles */}
          <div className="border-t border-slate-800 pt-3 space-y-2.5 text-xs">
            <label className="flex items-center justify-between text-slate-300">
              <span className="inline-flex items-center gap-1.5">
                <Flame className="w-3.5 h-3.5 text-amber-400" />
                <span>Thermal State</span>
              </span>
              <select
                value={thermal}
                onChange={(e) => setThermal(e.target.value as ThermalLevel)}
                className="bg-slate-950 border border-slate-700 rounded px-2 py-1 text-xs text-slate-200"
              >
                <option value="NOMINAL">Nominal</option>
                <option value="WARM">Light / Warm</option>
                <option value="MODERATE">Moderate</option>
                <option value="SEVERE">Severe</option>
              </select>
            </label>

            <label className="flex items-center justify-between text-slate-300 cursor-pointer">
              <span>Simulate MIUI Concurrent Block</span>
              <input
                type="checkbox"
                checked={miuiHalBlocksConcurrent}
                onChange={(e) => setMiuiHalBlocksConcurrent(e.target.checked)}
                className="accent-amber-400"
              />
            </label>

            <label className="flex items-center justify-between text-slate-300 cursor-pointer">
              <span className="inline-flex items-center gap-1.5">
                <Video className="w-3.5 h-3.5 text-slate-400" />
                <span>4K30 (Single-Cam/Out only)</span>
              </span>
              <input
                type="checkbox"
                checked={allow4k}
                disabled={isDual || outputMode === 'BOTH'}
                onChange={(e) => setAllow4k(e.target.checked)}
                className="accent-amber-400 disabled:opacity-40"
              />
            </label>

            <div className="flex items-center justify-between pt-1">
              <button
                type="button"
                onClick={() => setShowGrid((g) => !g)}
                className="inline-flex items-center gap-1 text-slate-300 hover:text-white"
              >
                <Grid3X3 className="w-3.5 h-3.5" />
                <span>{showGrid ? 'Grid On' : 'Grid Off'}</span>
              </button>
              <button
                type="button"
                onClick={() => setOrientationLocked((l) => !l)}
                className="inline-flex items-center gap-1 text-slate-300 hover:text-white"
              >
                {orientationLocked ? <Lock className="w-3.5 h-3.5 text-amber-400" /> : <LockOpen className="w-3.5 h-3.5" />}
                <span>{orientationLocked ? 'Orientation Locked' : 'Unlocked'}</span>
              </button>
              <button
                type="button"
                onClick={() => {
                  setPortraitBiasX(0);
                  setLandscapeBiasY(0);
                  setPipRect({ x: 0.62, y: 0.05, w: 0.33, h: 0.33 });
                }}
                className="inline-flex items-center gap-1 text-slate-400 hover:text-white"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                <span>Reset</span>
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
