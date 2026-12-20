import { useEffect, useMemo, useRef, useState } from 'react';
import {
  Bluetooth,
  CheckCircle2,
  ChevronRight,
  FileCode2,
  FileImage,
  Folder,
  LayoutGrid,
  Layers,
  Moon,
  Pause,
  Play,
  RotateCcw,
  Rows3,
  Shield,
  Sun,
  SunMoon,
  Volume2,
  AlertTriangle,
  Bell,
} from 'lucide-react';
import { PROJECT_FILES, TRANSPARENT_PNG_ASSETS } from '../data/projectBundle';
import {
  bucketFromRssi,
  classifyDisconnectReason,
  computeProximityTrend,
  computeSolarArc,
  createInitialKnownDevices,
  formatDropReasonLabel,
  formatDuration,
  formatSignalDetailed,
  formatSignalLabel,
  formatTimestamp,
  isMaskedMacAddress,
  KEY_MAKPOWER,
  KEY_NORD_BUDS,
  KEY_UNKNOWN,
  KEY_ZEB_THUNDER,
  matchBluetoothDevice,
  RETENTION_WINDOW_MS,
  TREND_UNAVAILABLE,
  WIRED_LABEL,
  type DropReasonProxy,
  type MatchOutcome,
  type PreviewDevice,
  type PreviewSession,
  type ThemeMode,
} from '../utils/joybeatEngine';

interface ZipPracticalPreviewProps {
  onSelectSourceFile: (path: string) => void;
}

type SectionTab = 'devices' | 'graphs' | 'logs' | 'diagnostics';
type InspectorTab = 'events' | 'matcher' | 'tree';

const SECTION_TABS: { id: SectionTab; label: string }[] = [
  { id: 'devices', label: 'Devices' },
  { id: 'graphs', label: 'Graphs' },
  { id: 'logs', label: 'Logs' },
  { id: 'diagnostics', label: 'Diagnostics' },
];

interface PopupState {
  id: number;
  device: PreviewDevice;
  isConnected: boolean;
  isUnknown: boolean;
  macMaskedByAndroid: boolean;
  batteryPct: number | null;
  volumePct: number;
  sessionDurationMs: number;
  lastRssiDbm: number | null;
  proximityTrend: string;
  disconnectReasonProxy: DropReasonProxy;
}

interface TreeEntry {
  path: string;
  name: string;
  folder: string;
  meta: string;
  selectablePath: string | null;
}

const AUTO_DISMISS_MS = 6000;
const MAX_TREND_SAMPLES = 4;

const THEME_TOKENS: Record<
  ThemeMode,
  {
    canvas: string;
    surface: string;
    surfaceAlt: string;
    border: string;
    text: string;
    textSec: string;
    muted: string;
    accent: string;
    accentSoft: string;
    warn: string;
    warnSoft: string;
    danger: string;
    dangerSoft: string;
    label: string;
  }
> = {
  day: {
    canvas: '#F3F6F8',
    surface: '#FFFFFF',
    surfaceAlt: '#EDF2F5',
    border: '#DDE5EC',
    text: '#0F172A',
    textSec: '#334155',
    muted: '#64748B',
    accent: '#0F766E',
    accentSoft: '#E5F4F2',
    warn: '#B45309',
    warnSoft: '#FEF3C7',
    danger: '#C2410C',
    dangerSoft: '#FFEDD5',
    label: 'Day',
  },
  night: {
    canvas: '#0F172A',
    surface: '#172136',
    surfaceAlt: '#1F2B44',
    border: '#2B3A57',
    text: '#F1F5F9',
    textSec: '#CBD5E1',
    muted: '#94A3B8',
    accent: '#2DD4BF',
    accentSoft: '#134E4A',
    warn: '#FBBF24',
    warnSoft: '#3B2A10',
    danger: '#FB923C',
    dangerSoft: '#431F12',
    label: 'Night',
  },
  dark: {
    canvas: '#05070A',
    surface: '#0E1218',
    surfaceAlt: '#161B24',
    border: '#232A36',
    text: '#F8FAFC',
    textSec: '#CBD5E1',
    muted: '#8B95A5',
    accent: '#2DD4BF',
    accentSoft: '#103130',
    warn: '#FBBF24',
    warnSoft: '#2F230D',
    danger: '#FB923C',
    dangerSoft: '#33180E',
    label: 'Dark',
  },
};

function MakpowerVector({ className = 'w-20 h-20' }: { className?: string }) {
  return (
    <svg viewBox="0 0 180 180" className={className} role="img" aria-label="Makpower">
      <circle cx="90" cy="90" r="64" fill="#E6F4F2" fillOpacity="0.4" />
      <path d="M56,74 C56,102 74,110 90,118" fill="none" stroke="#0F172A" strokeWidth="4.5" strokeLinecap="round" />
      <path d="M124,74 C124,102 106,110 90,118" fill="none" stroke="#0F172A" strokeWidth="4.5" strokeLinecap="round" />
      <path d="M90,118 L90,136" fill="none" stroke="#0F172A" strokeWidth="5" strokeLinecap="round" />
      <path d="M84,114 L96,114 L94,124 L86,124 Z" fill="#0F766E" />
      <path d="M111,88 L121,92 L117,104 L107,100 Z" fill="#0F766E" />
      <circle cx="114" cy="95.8" r="1.8" fill="#FFFFFF" />
      <path d="M43,54 C43,45 50,40 58,40 C65,40 70,46 70,54 L70,66 C70,73 64,77 56,77 C48,77 43,72 43,65 Z" fill="#0F172A" />
      <rect x="49" y="50" width="13" height="17" fill="#0F766E" />
      <path d="M137,54 C137,45 130,40 122,40 C115,40 110,46 110,54 L110,66 C110,73 116,77 124,77 C132,77 137,72 137,65 Z" fill="#0F172A" />
      <rect x="118" y="50" width="13" height="17" fill="#0F766E" />
      <rect x="85" y="134" width="10" height="12" fill="#334155" />
      <rect x="88" y="146" width="4" height="12" fill="#64748B" />
    </svg>
  );
}

function UnknownRadarSvg({ isDark }: { isDark: boolean }) {
  const ink = isDark ? '#FFFFFF' : '#000000';
  const coreBg = isDark ? '#1A1A1F' : '#F2F2F5';
  const sweepConic = isDark
    ? 'conic-gradient(from 0deg, transparent 0deg 260deg, rgba(255,255,255,0.22) 340deg, rgba(255,255,255,0.45) 360deg)'
    : 'conic-gradient(from 0deg, transparent 0deg 260deg, rgba(0,0,0,0.16) 340deg, rgba(0,0,0,0.34) 360deg)';
  return (
    <div className="relative w-28 h-28 flex items-center justify-center">
      <div
        className="absolute inset-0 rounded-full"
        style={{ border: `1px solid ${isDark ? 'rgba(255,255,255,0.10)' : 'rgba(0,0,0,0.10)'}` }}
      />
      <div
        className="absolute inset-4 rounded-full"
        style={{ border: `1px solid ${isDark ? 'rgba(255,255,255,0.14)' : 'rgba(0,0,0,0.14)'}` }}
      />
      <div className="anim-radar-sweep absolute inset-0 rounded-full" style={{ background: sweepConic }}>
        <div
          className="absolute left-1/2 top-1/2 w-1/2 h-[1.5px] -translate-y-1/2 origin-left"
          style={{ backgroundColor: ink, opacity: 0.72 }}
        />
      </div>
      <div className="anim-radar-ring-1 absolute inset-0 rounded-full" style={{ border: `1.5px solid ${ink}` }} />
      <div className="anim-radar-ring-2 absolute inset-0 rounded-full" style={{ border: `1.5px solid ${ink}` }} />
      <div className="anim-radar-ring-3 absolute inset-0 rounded-full" style={{ border: `1.5px solid ${ink}` }} />
      <div
        className="relative w-12 h-12 rounded-full flex items-center justify-center anim-radar-core"
        style={{ backgroundColor: coreBg, border: `1px solid ${isDark ? 'rgba(255,255,255,0.22)' : 'rgba(0,0,0,0.2)'}` }}
      >
        <AlertTriangle className="w-5 h-5" style={{ color: ink }} />
      </div>
    </div>
  );
}

function getDeviceAccent(deviceKey: string, isDark: boolean) {
  if (deviceKey === KEY_MAKPOWER) {
    return isDark
      ? { primary: '#38BDF8', glow: '#0EA5E9', softBg: '#0C2A3B', onPrimary: '#04141F' }
      : { primary: '#0284C7', glow: '#38BDF8', softBg: '#E0F2FE', onPrimary: '#FFFFFF' };
  }
  if (deviceKey === KEY_NORD_BUDS) {
    return isDark
      ? { primary: '#4ADE80', glow: '#22C55E', softBg: '#0B2D1A', onPrimary: '#051A0D' }
      : { primary: '#16A34A', glow: '#4ADE80', softBg: '#DCFCE7', onPrimary: '#FFFFFF' };
  }
  if (deviceKey === KEY_ZEB_THUNDER) {
    return isDark
      ? { primary: '#2DD4BF', glow: '#14B8A6', softBg: '#0C2E2B', onPrimary: '#041E1C' }
      : { primary: '#0D9488', glow: '#2DD4BF', softBg: '#CCFBF1', onPrimary: '#FFFFFF' };
  }
  return isDark
    ? { primary: '#FFFFFF', glow: '#E4E4E7', softBg: '#1A1A1F', onPrimary: '#000000' }
    : { primary: '#000000', glow: '#52525B', softBg: '#F2F2F5', onPrimary: '#FFFFFF' };
}

function DeviceArtwork({
  device,
  active,
  isDark = false,
  sizeClass = 'w-20 h-20',
}: {
  device: PreviewDevice;
  active: boolean;
  isDark?: boolean;
  sizeClass?: string;
}) {
  const animClass = active ? 'anim-float-3d' : 'anim-float-3d-idle';
  const glowAnim = active ? 'anim-under-glow' : 'anim-under-glow-idle';
  if (device.deviceKey === KEY_UNKNOWN) return <UnknownRadarSvg isDark={isDark} />;
  const accent = getDeviceAccent(device.deviceKey, isDark);
  return (
    <div className="relative inline-flex items-center justify-center pb-2">
      <div
        aria-hidden="true"
        className={`pointer-events-none absolute bottom-0 left-1/2 -translate-x-1/2 w-[82%] h-[22%] rounded-full blur-[5px] ${glowAnim}`}
        style={{
          background: `radial-gradient(ellipse at center, ${accent.glow}CC 0%, ${accent.primary}66 48%, transparent 78%)`,
        }}
      />
      {device.isVector ? (
        <div className={`relative z-10 ${animClass}`}>
          <MakpowerVector className={sizeClass} />
        </div>
      ) : (
        <img
          src={device.imageUrl ?? ''}
          alt={device.displayName}
          referrerPolicy="no-referrer"
          className={`relative z-10 ${sizeClass} object-contain ${animClass}`}
        />
      )}
    </div>
  );
}

export function ZipPracticalPreview({ onSelectSourceFile }: ZipPracticalPreviewProps) {
  const [sectionTab, setSectionTab] = useState<SectionTab>('devices');
  const [inspectorTab, setInspectorTab] = useState<InspectorTab>('events');
  const [themeMode, setThemeMode] = useState<ThemeMode>('day');
  const [autoSlide, setAutoSlide] = useState(true);
  const [verticalDeck, setVerticalDeck] = useState(false);

  const [knownDevices, setKnownDevices] = useState<PreviewDevice[]>(createInitialKnownDevices);
  const [sessions, setSessions] = useState<PreviewSession[]>([]);
  const [activeKey, setActiveKey] = useState<string | null>(null);
  const [activeBtKey, setActiveBtKey] = useState<string | null>(null);
  const [recentRssiSamples, setRecentRssiSamples] = useState<number[]>([]);
  const [serviceRunning, setServiceRunning] = useState(true);
  const [nowMs, setNowMs] = useState(() => Date.now());
  const [lifecycleNote, setLifecycleNote] = useState<string | null>(null);

  const [permOverlay, setPermOverlay] = useState(true);
  const [permBluetooth, setPermBluetooth] = useState(true);
  const [permNotif, setPermNotif] = useState(true);
  const [btEnabled, setBtEnabled] = useState(true);

  const [batteryAvailable, setBatteryAvailable] = useState(true);
  const [batteryValue, setBatteryValue] = useState(82);
  const [rssiAvailable, setRssiAvailable] = useState(true);
  const [rssiValue, setRssiValue] = useState(-62);
  const [volumePct, setVolumePct] = useState(48);
  const [wiredHasMic, setWiredHasMic] = useState(true);

  const [matcherName, setMatcherName] = useState('Buds Pro 3');
  const [matcherMac, setMatcherMac] = useState('02:00:00:00:00:00');
  const [autoBindEnabled, setAutoBindEnabled] = useState(true);
  const [lastMatch, setLastMatch] = useState<MatchOutcome | null>(null);

  const [expandedFolders, setExpandedFolders] = useState<Record<string, boolean>>({
    'app/src/main/java/com/joybeat/app': true,
    'app/src/main/java/com/joybeat/app/ui': true,
    'app/src/main/res/drawable': true,
  });

  const [popup, setPopup] = useState<PopupState | null>(null);
  const [fallbackToast, setFallbackToast] = useState<string | null>(null);
  const dismissTimerRef = useRef<number | null>(null);
  const toastTimerRef = useRef<number | null>(null);
  const lastInteractionRef = useRef<number>(0);
  const nextSessionIdRef = useRef(1);
  const nextPopupIdRef = useRef(1);

  const tk = THEME_TOKENS[themeMode];
  const hasOpenSession = sessions.some((s) => s.endMs === null);

  useEffect(() => {
    const id = window.setInterval(() => setNowMs(Date.now()), hasOpenSession ? 1000 : 30000);
    return () => window.clearInterval(id);
  }, [hasOpenSession]);

  // Auto-Slide smoothly cycles sections and pauses on touch/click/popup.
  useEffect(() => {
    if (!autoSlide || popup !== null) return;
    const id = window.setInterval(() => {
      if (Date.now() - lastInteractionRef.current < 6500) return;
      setSectionTab((prev) => {
        const idx = SECTION_TABS.findIndex((t) => t.id === prev);
        return SECTION_TABS[(idx + 1) % SECTION_TABS.length].id;
      });
    }, 6500);
    return () => window.clearInterval(id);
  }, [autoSlide, popup]);

  useEffect(() => {
    return () => {
      if (dismissTimerRef.current !== null) window.clearTimeout(dismissTimerRef.current);
      if (toastTimerRef.current !== null) window.clearTimeout(toastTimerRef.current);
    };
  }, []);

  const markInteraction = () => {
    lastInteractionRef.current = Date.now();
  };

  const dismissPopup = () => {
    if (dismissTimerRef.current !== null) {
      window.clearTimeout(dismissTimerRef.current);
      dismissTimerRef.current = null;
    }
    setPopup(null);
  };

  const presentPopup = (data: Omit<PopupState, 'id'>) => {
    markInteraction();
    if (!permOverlay) {
      // High-priority notification fallback when overlay permission is off
      const msg = data.isUnknown
        ? 'Notification alert: Srikn, this is not your device'
        : `${data.device.displayName} ${data.isConnected ? 'connected' : 'disconnected'} (overlay off → notification fallback)`;
      setFallbackToast(msg);
      if (toastTimerRef.current !== null) window.clearTimeout(toastTimerRef.current);
      toastTimerRef.current = window.setTimeout(() => setFallbackToast(null), 4500);
      return;
    }
    if (dismissTimerRef.current !== null) window.clearTimeout(dismissTimerRef.current);
    setPopup({ ...data, id: nextPopupIdRef.current++ });
    dismissTimerRef.current = window.setTimeout(() => {
      setPopup(null);
      dismissTimerRef.current = null;
    }, AUTO_DISMISS_MS);
  };

  const cycleTheme = () => {
    markInteraction();
    setThemeMode((prev) => (prev === 'day' ? 'night' : prev === 'night' ? 'dark' : 'day'));
  };

  const computeDeviceAgg = (list: PreviewSession[], key: string, ts: number) => {
    const cutoff24h = ts - 24 * 60 * 60 * 1000;
    let connects = 0;
    let drops = 0;
    let sessionCount = 0;
    let firstSessionMs = 0;
    let last24hMs = 0;
    let lastRssi: number | null = null;
    let lastTrend = TREND_UNAVAILABLE;

    for (const s of list) {
      if (s.deviceKey !== key) continue;
      const dur = s.endMs === null ? Math.max(0, ts - s.startMs) : s.durationMs;
      connects += 1;
      sessionCount += 1;
      firstSessionMs = dur;
      drops += s.disconnectCount;
      if (s.startMs >= cutoff24h || (s.endMs ?? ts) >= cutoff24h) last24hMs += dur;
      if (lastRssi === null && s.lastRssiDbm !== null) {
        lastRssi = s.lastRssiDbm;
        lastTrend = s.proximityTrend;
      }
    }
    return { connects, drops, sessionCount, firstSessionMs, last24hMs, lastRssi, lastTrend };
  };

  const dashboard = useMemo(() => {
    const cutoff24h = nowMs - 24 * 60 * 60 * 1000;
    const hourly = Array(24).fill(0);
    const hourlyByDevice: Record<string, number[]> = {
      [KEY_ZEB_THUNDER]: Array(24).fill(0),
      [KEY_NORD_BUDS]: Array(24).fill(0),
      [KEY_MAKPOWER]: Array(24).fill(0),
    };
    let total24h = 0;
    let totalConnects = 0;
    let totalDrops = 0;
    const perKnown = new Map<string, number>();

    for (const s of sessions) {
      if (!s.isKnown || s.deviceKey === KEY_UNKNOWN) continue;
      const dur = s.endMs === null ? Math.max(0, nowMs - s.startMs) : s.durationMs;
      totalConnects += 1;
      totalDrops += s.disconnectCount;
      perKnown.set(s.deviceKey, (perKnown.get(s.deviceKey) ?? 0) + dur);
      if (s.startMs >= cutoff24h || (s.endMs ?? nowMs) >= cutoff24h) {
        total24h += dur;
        const hr = new Date(s.startMs).getHours();
        const mins = Math.max(dur > 0 ? 1 : 0, Math.floor(dur / 60000));
        hourly[hr] = Math.min(60, hourly[hr] + mins);
        if (hourlyByDevice[s.deviceKey]) {
          hourlyByDevice[s.deviceKey][hr] = Math.min(60, hourlyByDevice[s.deviceKey][hr] + mins);
        }
      }
    }

    let mostUsedKey: string | null = null;
    let mostUsedMs = 0;
    for (const [k, ms] of perKnown.entries()) {
      if (ms > mostUsedMs) {
        mostUsedMs = ms;
        mostUsedKey = k;
      }
    }

    return { hourly, hourlyByDevice, total24h, totalConnects, totalDrops, mostUsedKey };
  }, [sessions, nowMs]);

  const solarArc = useMemo(() => computeSolarArc(nowMs), [nowMs]);

  const featuredDevice = useMemo(() => {
    return (
      knownDevices.find((d) => d.deviceKey === activeKey) ??
      knownDevices.find((d) => d.deviceKey === dashboard.mostUsedKey) ??
      knownDevices[0]
    );
  }, [knownDevices, activeKey, dashboard.mostUsedKey]);

  const currentRssi = rssiAvailable ? rssiValue : null;
  const currentBattery = batteryAvailable ? batteryValue : null;

  const simulateConnect = (targetKey: string, overrideName?: string, overrideMac?: string) => {
    const ts = Date.now();
    setNowMs(ts);
    setServiceRunning(true);
    setLifecycleNote(null);

    let device: PreviewDevice;
    let isUnknown = false;
    let macMasked = false;
    let workingDevices = knownDevices;

    if (targetKey === KEY_MAKPOWER) {
      const found = knownDevices.find((d) => d.deviceKey === KEY_MAKPOWER)!;
      device = { ...found, lastHasMic: wiredHasMic, lastBatteryPct: null };
      workingDevices = knownDevices.map((d) => (d.deviceKey === KEY_MAKPOWER ? device : d));
    } else if (targetKey === KEY_UNKNOWN) {
      const res = matchBluetoothDevice(
        knownDevices,
        overrideName ?? 'JBL Tune 510BT',
        overrideMac ?? 'A4:77:33:90:1B:4E',
        autoBindEnabled,
      );
      device = res.device;
      isUnknown = res.isUnknown;
      macMasked = res.macMaskedByAndroid;
      workingDevices = res.updatedDevices;
    } else {
      const found = knownDevices.find((d) => d.deviceKey === targetKey)!;
      const sampleMac = targetKey === KEY_NORD_BUDS ? '02:00:00:00:00:00' : '41:42:9A:00:11:22';
      macMasked = isMaskedMacAddress(sampleMac);
      device = { ...found, lastBatteryPct: currentBattery };
      workingDevices = knownDevices.map((d) => (d.deviceKey === targetKey ? device : d));
    }

    setKnownDevices(workingDevices);

    const isBt = device.connectionType === 'BLUETOOTH';
    const rssiVal = isBt ? currentRssi : null;
    const initSamples = rssiVal !== null ? [rssiVal] : [];
    const initTrend = isBt ? computeProximityTrend(initSamples) : WIRED_LABEL;
    if (isBt) {
      setActiveBtKey(device.deviceKey);
      setRecentRssiSamples(initSamples);
    }

    const closedPrev = sessions.map((s) =>
      s.deviceKey === device.deviceKey && s.endMs === null
        ? {
            ...s,
            endMs: ts,
            durationMs: Math.max(0, ts - s.startMs),
            disconnectCount: 1,
            disconnectReasonProxy: classifyDisconnectReason(s.lastRssiDbm, s.weakSignalEvents, false),
          }
        : s,
    );

    const newSession: PreviewSession = {
      id: nextSessionIdRef.current++,
      deviceKey: device.deviceKey,
      deviceName: device.displayName,
      deviceMac: device.macAddress,
      connectionType: device.connectionType,
      isKnown: !isUnknown,
      startMs: ts,
      endMs: null,
      durationMs: 0,
      disconnectCount: 0,
      avgVolumePct: volumePct,
      maxVolumePct: volumePct,
      batteryPct: isBt ? currentBattery : null,
      hasMic: !isBt ? wiredHasMic : false,
      minRssiDbm: rssiVal,
      avgRssiDbm: rssiVal,
      maxRssiDbm: rssiVal,
      lastRssiDbm: rssiVal,
      rssiSum: rssiVal ?? 0,
      rssiSamples: rssiVal !== null ? 1 : 0,
      weakSignalEvents: rssiVal !== null && rssiVal <= -81 ? 1 : 0,
      proximityTrend: initTrend,
      disconnectReasonProxy: 'unknown',
    };

    setSessions([newSession, ...closedPrev]);
    setActiveKey(device.deviceKey);

    presentPopup({
      device,
      isConnected: true,
      isUnknown,
      macMaskedByAndroid: macMasked,
      batteryPct: isBt ? currentBattery : null,
      volumePct,
      sessionDurationMs: 0,
      lastRssiDbm: rssiVal,
      proximityTrend: initTrend,
      disconnectReasonProxy: 'unknown',
    });
  };

  const simulateDisconnect = (targetKey: string, manualTrigger = false) => {
    const ts = Date.now();
    setNowMs(ts);
    const open = sessions.find((s) => s.deviceKey === targetKey && s.endMs === null);
    const known = knownDevices.find((d) => d.deviceKey === targetKey);
    const isUnknown = targetKey === KEY_UNKNOWN;
    const device: PreviewDevice =
      known ?? {
        deviceKey: KEY_UNKNOWN,
        displayName: open?.deviceName ?? 'Unknown Bluetooth device',
        subtitle: 'Unrecognized audio accessory',
        macAddress: open?.deviceMac ?? '',
        connectionType: 'BLUETOOTH',
        imageUrl: null,
        isVector: true,
        lastBatteryPct: null,
        lastHasMic: false,
      };
    const isBt = device.connectionType === 'BLUETOOTH';
    const finalRssi = isBt ? currentRssi : null;
    const finalTrend = isBt ? computeProximityTrend(recentRssiSamples) : WIRED_LABEL;
    let durationMs = 0;
    let reason: DropReasonProxy = manualTrigger || !isBt ? 'manual_disconnect' : 'sudden_drop';

    const cutoffMs = ts - RETENTION_WINDOW_MS;
    const nextSessions = sessions
      .map((s) => {
        if (s.deviceKey === targetKey && s.endMs === null) {
          durationMs = Math.max(1000, ts - s.startMs);
          const weakEvents = s.weakSignalEvents + (finalRssi !== null && finalRssi <= -81 ? 1 : 0);
          reason = isBt ? classifyDisconnectReason(finalRssi ?? s.lastRssiDbm, weakEvents, manualTrigger) : 'manual_disconnect';
          return {
            ...s,
            endMs: ts,
            durationMs,
            disconnectCount: 1,
            lastRssiDbm: finalRssi ?? s.lastRssiDbm,
            weakSignalEvents: weakEvents,
            proximityTrend: finalTrend,
            disconnectReasonProxy: reason,
          };
        }
        return s;
      })
      .filter((s) => s.endMs === null || s.endMs >= cutoffMs);

    setSessions(nextSessions);
    if (activeBtKey === targetKey) {
      setActiveBtKey(null);
      setRecentRssiSamples([]);
    }
    if (activeKey === targetKey) setActiveKey(null);

    presentPopup({
      device,
      isConnected: false,
      isUnknown,
      macMaskedByAndroid: false,
      batteryPct: isBt ? device.lastBatteryPct : null,
      volumePct,
      sessionDurationMs: durationMs,
      lastRssiDbm: finalRssi,
      proximityTrend: finalTrend,
      disconnectReasonProxy: reason,
    });
  };

  const simulateRssiSample = () => {
    if (!activeBtKey || !rssiAvailable) {
      setLifecycleNote('Connect a Bluetooth device with RSSI enabled to record a sample.');
      return;
    }
    const next = [...recentRssiSamples, rssiValue].slice(-MAX_TREND_SAMPLES);
    const trend = computeProximityTrend(next);
    setRecentRssiSamples(next);
    setSessions((prev) =>
      prev.map((s) =>
        s.deviceKey === activeBtKey && s.endMs === null
          ? {
              ...s,
              lastRssiDbm: rssiValue,
              minRssiDbm: s.minRssiDbm !== null ? Math.min(s.minRssiDbm, rssiValue) : rssiValue,
              maxRssiDbm: s.maxRssiDbm !== null ? Math.max(s.maxRssiDbm, rssiValue) : rssiValue,
              avgRssiDbm: Math.round((s.rssiSum + rssiValue) / (s.rssiSamples + 1)),
              rssiSum: s.rssiSum + rssiValue,
              rssiSamples: s.rssiSamples + 1,
              weakSignalEvents: s.weakSignalEvents + (rssiValue <= -81 ? 1 : 0),
              proximityTrend: trend,
            }
          : s,
      ),
    );
    setLifecycleNote(`Recorded ${rssiValue} dBm · ${bucketFromRssi(rssiValue)} · ${trend}`);
  };

  const simulateOrphanRecovery = () => {
    let closed = 0;
    setSessions((prev) =>
      prev.map((s) => {
        if (s.endMs === null) {
          closed += 1;
          return {
            ...s,
            endMs: s.startMs,
            durationMs: 0,
            disconnectCount: 0,
            disconnectReasonProxy: 'interrupted_recovery',
          };
        }
        return s;
      }),
    );
    setActiveKey(null);
    setActiveBtKey(null);
    setRecentRssiSamples([]);
    setLifecycleNote(
      closed > 0
        ? `Closed ${closed} interrupted session(s) cleanly with 0 sec duration.`
        : 'No open sessions found — connect a device first.',
    );
  };

  const handleRunMatcher = () => {
    const res = matchBluetoothDevice(knownDevices, matcherName, matcherMac, autoBindEnabled);
    setKnownDevices(res.updatedDevices);
    setLastMatch(res);
    simulateConnect(res.isUnknown ? KEY_UNKNOWN : res.device.deviceKey, matcherName, matcherMac);
  };

  const handleReset = () => {
    dismissPopup();
    setKnownDevices(createInitialKnownDevices());
    setSessions([]);
    setActiveKey(null);
    setActiveBtKey(null);
    setRecentRssiSamples([]);
    setLastMatch(null);
    setLifecycleNote(null);
    setFallbackToast(null);
    setSectionTab('devices');
  };

  const groupedTree = useMemo(() => {
    const entries: TreeEntry[] = [
      ...PROJECT_FILES.map((f) => {
        const idx = f.path.lastIndexOf('/');
        return {
          path: f.path,
          name: f.name,
          folder: idx === -1 ? '(root)' : f.path.slice(0, idx),
          meta: `${f.lines}L`,
          selectablePath: f.path,
        };
      }),
      ...TRANSPARENT_PNG_ASSETS.map((a) => {
        const idx = a.zipPath.lastIndexOf('/');
        return {
          path: a.zipPath,
          name: a.zipPath.slice(idx + 1),
          folder: a.zipPath.slice(0, idx),
          meta: '512×512 PNG',
          selectablePath: null,
        };
      }),
    ];
    const map = new Map<string, TreeEntry[]>();
    for (const e of entries) {
      const list = map.get(e.folder) ?? [];
      list.push(e);
      map.set(e.folder, list);
    }
    return Array.from(map.entries()).sort((a, b) => a[0].localeCompare(b[0]));
  }, []);

  // Solar arc SVG points
  const arcX = 150 + 112 * Math.cos(Math.PI * (1 - solarArc.progress));
  const arcY = 92 - 68 * Math.sin(Math.PI * (1 - solarArc.progress));
  const maxHour = Math.max(10, ...dashboard.hourly);
  const plannerSlots = [
    { name: 'Morning', window: '5 AM – 12 PM', mins: dashboard.hourly.slice(5, 12).reduce((a, b) => a + b, 0) },
    { name: 'Afternoon', window: '12 PM – 5 PM', mins: dashboard.hourly.slice(12, 17).reduce((a, b) => a + b, 0) },
    { name: 'Evening', window: '5 PM – 9 PM', mins: dashboard.hourly.slice(17, 21).reduce((a, b) => a + b, 0) },
    {
      name: 'Night',
      window: '9 PM – 5 AM',
      mins:
        dashboard.hourly.slice(21, 24).reduce((a, b) => a + b, 0) +
        dashboard.hourly.slice(0, 5).reduce((a, b) => a + b, 0),
    },
  ];

  return (
    <section id="preview" className="space-y-5">
      <div className="flex flex-col md:flex-row md:items-end justify-between gap-4">
        <div>
          <h2 className="text-xl font-semibold tracking-tight text-[#0F172A]">
            Practical Compose Preview
          </h2>
          <p className="mt-1 text-sm text-[#475569]">
            Live interactive preview of Joybeat v2 (Material 3 Compose, Auto-Slide pager, Day/Night/Dark themes, continuous 3D float &amp; Unknown radar alert, Solar Arc, 24h graphs, editorial 48h logs, and 3 permission diagnostics). Zero Test button on Devices.
          </p>
        </div>

        <button
          type="button"
          onClick={handleReset}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium text-[#334155] bg-white border border-[#E2E8F0] rounded-lg hover:bg-[#F8FAFC] transition-colors whitespace-nowrap shrink-0 cursor-pointer self-start md:self-auto"
        >
          <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
          Reset preview
        </button>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
        {/* LEFT: Interactive Android Material 3 Phone Frame */}
        <div className="lg:col-span-5 flex justify-center">
          <div className="relative w-full max-w-[358px] h-[712px] rounded-[36px] bg-[#0F172A] p-2.5 shadow-2xl">
            <div
              onPointerDown={markInteraction}
              onScroll={markInteraction}
              className="relative w-full h-full rounded-[28px] overflow-hidden flex flex-col transition-colors duration-300"
              style={{ backgroundColor: tk.canvas, color: tk.text }}
            >
              {/* Status Bar */}
              <div
                className="h-7 px-5 flex items-center justify-between text-[11px] font-medium shrink-0 tabular-nums"
                style={{ color: tk.muted }}
              >
                <span>{solarArc.currentTimeLabel}</span>
                <span>Offline · Material 3</span>
              </div>

              {/* Brand + Auto-Slide + Day/Night/Dark Toggle */}
              <div className="px-4 pt-1 pb-2.5 flex items-center justify-between gap-2 shrink-0">
                <div className="min-w-0">
                  <div className="text-[20px] font-semibold tracking-tight leading-tight">Joybeat</div>
                  <div className="text-[11px] truncate" style={{ color: tk.muted }}>
                    {activeKey ? 'Live audio session active' : serviceRunning ? 'Monitoring connected devices' : 'Monitor paused'}
                  </div>
                </div>
                <div className="flex items-center gap-1.5 shrink-0">
                  <button
                    type="button"
                    onClick={() => {
                      markInteraction();
                      setAutoSlide((v) => !v);
                    }}
                    className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl text-[11px] font-medium cursor-pointer border"
                    style={{
                      backgroundColor: autoSlide ? tk.accentSoft : tk.surface,
                      color: autoSlide ? tk.accent : tk.textSec,
                      borderColor: autoSlide ? tk.accent : tk.border,
                    }}
                  >
                    {autoSlide ? <Pause className="w-3 h-3" /> : <Play className="w-3 h-3" />}
                    {autoSlide ? 'Auto' : 'Paused'}
                  </button>
                  <button
                    type="button"
                    onClick={cycleTheme}
                    className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl text-[11px] font-medium cursor-pointer border"
                    style={{
                      backgroundColor: tk.surface,
                      color: tk.text,
                      borderColor: tk.border,
                    }}
                  >
                    {themeMode === 'day' ? (
                      <Sun className="w-3 h-3" />
                    ) : themeMode === 'night' ? (
                      <SunMoon className="w-3 h-3" />
                    ) : (
                      <Moon className="w-3 h-3" />
                    )}
                    {tk.label}
                  </button>
                </div>
              </div>

              {/* Horizontally Scrollable Top Section Bar */}
              <div className="flex items-center gap-2 px-4 pb-3 overflow-x-auto shrink-0">
                {SECTION_TABS.map((t) => {
                  const selected = sectionTab === t.id;
                  return (
                    <button
                      key={t.id}
                      type="button"
                      onClick={() => {
                        markInteraction();
                        setSectionTab(t.id);
                      }}
                      className="px-3.5 py-2 rounded-xl text-[12px] font-semibold whitespace-nowrap shrink-0 cursor-pointer border transition-colors"
                      style={{
                        backgroundColor: selected ? tk.text : tk.surface,
                        color: selected ? tk.canvas : tk.textSec,
                        borderColor: selected ? tk.text : tk.border,
                      }}
                    >
                      {t.label}
                    </button>
                  );
                })}
              </div>

              {/* Fallback Notification Banner when Overlay Permission is Off */}
              {fallbackToast && (
                <div
                  className="mx-4 mb-2 px-3 py-2 rounded-xl text-[11px] font-medium flex items-center gap-2 border shrink-0"
                  style={{ backgroundColor: tk.warnSoft, color: tk.warn, borderColor: tk.warn }}
                >
                  <Bell className="w-3.5 h-3.5 shrink-0" />
                  <span className="truncate">{fallbackToast}</span>
                </div>
              )}

              {/* Scrollable Section Body */}
              <div
                onScroll={markInteraction}
                className="flex-1 overflow-y-auto px-4 pb-5 space-y-3.5"
              >
                {sectionTab === 'devices' && (
                  <>
                    {/* Side-by-side Hero Featured Card */}
                    {featuredDevice && (() => {
                      const isDarkHero = themeMode !== 'day';
                      const heroAccent = getDeviceAccent(featuredDevice.deviceKey, isDarkHero);
                      const isHeroActive = activeKey === featuredDevice.deviceKey;
                      return (
                        <div
                          className="rounded-3xl p-4 border flex items-center gap-3.5"
                          style={{
                            backgroundColor: tk.surface,
                            borderColor: isHeroActive ? heroAccent.primary : `${heroAccent.primary}44`,
                          }}
                        >
                          <div
                            className="w-24 h-24 rounded-2xl flex items-center justify-center shrink-0"
                            style={{ backgroundColor: `${heroAccent.softBg}99` }}
                          >
                            <DeviceArtwork
                              device={featuredDevice}
                              active={isHeroActive}
                              isDark={isDarkHero}
                              sizeClass="w-[74px] h-[74px]"
                            />
                          </div>
                          <div className="min-w-0 flex-1 space-y-1.5">
                            <div className="flex items-center gap-1.5">
                              <span
                                className="w-2 h-2 rounded-full"
                                style={{
                                  backgroundColor: isHeroActive ? heroAccent.primary : tk.muted,
                                }}
                              />
                              <span
                                className="text-[11px] font-medium"
                                style={{
                                  color: isHeroActive ? heroAccent.primary : tk.muted,
                                }}
                              >
                                {isHeroActive ? 'Connected Now' : 'Standby'}
                              </span>
                            </div>
                            <div className="text-[15px] font-semibold leading-tight truncate">
                              {featuredDevice.displayName}
                            </div>
                            <div className="text-[11px] truncate" style={{ color: tk.muted }}>
                              {featuredDevice.subtitle}
                            </div>
                            <div className="flex items-center gap-1.5 flex-wrap pt-0.5 tabular-nums">
                              <span
                                className="px-2 py-0.5 rounded-lg text-[10px] font-medium"
                                style={{ backgroundColor: tk.surfaceAlt, color: tk.textSec }}
                              >
                                {featuredDevice.connectionType === 'WIRED'
                                  ? 'Wired'
                                  : featuredDevice.lastBatteryPct !== null
                                    ? `${featuredDevice.lastBatteryPct}%`
                                    : 'Battery N/A'}
                              </span>
                              <span
                                className="px-2 py-0.5 rounded-lg text-[10px] font-medium"
                                style={{ backgroundColor: tk.surfaceAlt, color: tk.textSec }}
                              >
                                Vol {volumePct}%
                              </span>
                            </div>
                          </div>
                        </div>
                      );
                    })()}

                    {/* Quick real summary tiles */}
                    <div className="grid grid-cols-3 gap-2 tabular-nums">
                      {[
                        { label: '24h Listen', value: formatDuration(dashboard.total24h) },
                        { label: 'Connects', value: String(dashboard.totalConnects) },
                        { label: 'Drops', value: String(dashboard.totalDrops) },
                      ].map((tile) => (
                        <div
                          key={tile.label}
                          className="rounded-2xl p-2.5 border"
                          style={{ backgroundColor: tk.surface, borderColor: tk.border }}
                        >
                          <div className="text-[10px]" style={{ color: tk.muted }}>
                            {tile.label}
                          </div>
                          <div className="text-[13px] font-semibold mt-0.5">{tile.value}</div>
                        </div>
                      ))}
                    </div>

                    {/* Devices Deck Header (STRICTLY NO Test button) */}
                    <div className="flex items-center justify-between pt-1">
                      <div>
                        <div className="text-[15px] font-semibold">Your Audio Deck</div>
                        <div className="text-[11px]" style={{ color: tk.muted }}>
                          {verticalDeck ? 'Vertical stack' : 'Swipe horizontally to compare'}
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => setVerticalDeck((v) => !v)}
                        aria-label="Toggle deck layout"
                        className="w-9 h-9 rounded-xl border flex items-center justify-center cursor-pointer"
                        style={{ backgroundColor: tk.surface, borderColor: tk.border, color: tk.text }}
                      >
                        {verticalDeck ? <LayoutGrid className="w-4 h-4" /> : <Rows3 className="w-4 h-4" />}
                      </button>
                    </div>

                    {/* Devices Cards with 5 stacked metrics */}
                    <div
                      className={
                        verticalDeck
                          ? 'space-y-3'
                          : 'flex gap-3 overflow-x-auto pb-2 snap-x snap-mandatory'
                      }
                    >
                      {knownDevices.map((dev) => {
                        const agg = computeDeviceAgg(sessions, dev.deviceKey, nowMs);
                        const isConn = activeKey === dev.deviceKey;
                        const isWired = dev.connectionType === 'WIRED';
                        const isDarkCard = themeMode !== 'day';
                        const devAccent = getDeviceAccent(dev.deviceKey, isDarkCard);
                        return (
                          <div
                            key={dev.deviceKey}
                            className={`rounded-2xl p-4 border space-y-2.5 ${
                              verticalDeck ? 'w-full' : 'w-[264px] shrink-0 snap-start'
                            }`}
                            style={{
                              backgroundColor: tk.surface,
                              borderColor: isConn ? devAccent.primary : `${devAccent.primary}40`,
                            }}
                          >
                            <div className="flex items-center gap-3">
                              <DeviceArtwork device={dev} active={isConn} isDark={isDarkCard} sizeClass="w-12 h-12" />
                              <div className="min-w-0 flex-1">
                                <div className="text-[14px] font-semibold truncate">{dev.displayName}</div>
                                <div
                                  className="text-[11px] tabular-nums"
                                  style={{ color: isConn ? devAccent.primary : tk.muted }}
                                >
                                  {isConn
                                    ? 'Active session'
                                    : isWired
                                      ? 'Wired 3.5mm audio'
                                      : dev.lastBatteryPct !== null
                                        ? `Battery: ${dev.lastBatteryPct}%`
                                        : 'Battery not available'}
                                </div>
                              </div>
                            </div>

                            <div className="h-px" style={{ backgroundColor: tk.border }} />

                            <div className="space-y-2 text-[12px] tabular-nums">
                              <div className="flex justify-between">
                                <span style={{ color: tk.muted }}>Connects</span>
                                <span className="font-semibold">{agg.connects}</span>
                              </div>
                              <div className="flex justify-between">
                                <span style={{ color: tk.muted }}>Drops</span>
                                <span className="font-semibold">{agg.drops}</span>
                              </div>
                              <div className="flex justify-between">
                                <span style={{ color: tk.muted }}>Sessions</span>
                                <span className="font-semibold">{agg.sessionCount}</span>
                              </div>
                              <div className="flex justify-between gap-2">
                                <span style={{ color: tk.muted }}>Signal</span>
                                <span className="font-semibold truncate">
                                  {isWired ? WIRED_LABEL : formatSignalLabel(agg.lastRssi, false)}
                                </span>
                              </div>
                              <div className="flex justify-between gap-2">
                                <span style={{ color: tk.muted }}>First / 24h</span>
                                <span className="font-semibold truncate">
                                  {formatDuration(agg.firstSessionMs)} · {formatDuration(agg.last24hMs)}
                                </span>
                              </div>
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  </>
                )}

                {sectionTab === 'graphs' && (
                  <>
                    {/* Solar Arc Card */}
                    <div
                      className="rounded-3xl p-4 border space-y-2"
                      style={{ backgroundColor: tk.surface, borderColor: tk.border }}
                    >
                      <div className="flex items-start justify-between">
                        <div>
                          <div className="text-[14px] font-semibold">
                            {solarArc.isDaylight ? 'Daylight Rhythm' : 'Night Rhythm'}
                          </div>
                          <div className="text-[11px] tabular-nums" style={{ color: tk.muted }}>
                            Local clock · {solarArc.currentTimeLabel}
                          </div>
                        </div>
                        <span
                          className="px-2 py-0.5 rounded-lg text-[10px] font-medium"
                          style={{
                            backgroundColor: solarArc.isDaylight ? tk.warnSoft : tk.surfaceAlt,
                            color: solarArc.isDaylight ? tk.warn : tk.textSec,
                          }}
                        >
                          {solarArc.isDaylight ? 'Sun Above' : 'After Sunset'}
                        </span>
                      </div>
                      <svg viewBox="0 0 300 108" className="w-full h-24">
                        <line x1="28" y1="92" x2="272" y2="92" stroke={tk.border} strokeWidth="2" />
                        <path
                          d="M 38 92 A 112 68 0 0 1 262 92"
                          fill="none"
                          stroke={tk.border}
                          strokeWidth="2.5"
                          strokeDasharray="6 6"
                        />
                        <circle
                          cx={arcX}
                          cy={arcY}
                          r="12"
                          fill={solarArc.isDaylight ? '#F59E0B' : '#818CF8'}
                          fillOpacity="0.22"
                        />
                        <circle
                          cx={arcX}
                          cy={arcY}
                          r="6"
                          fill={solarArc.isDaylight ? '#F59E0B' : '#818CF8'}
                        />
                      </svg>
                      <div className="flex justify-between text-[11px] tabular-nums">
                        <div>
                          <div style={{ color: tk.muted }}>Sunrise</div>
                          <div className="font-semibold">{solarArc.sunriseLabel}</div>
                        </div>
                        <div className="text-right">
                          <div style={{ color: tk.muted }}>Sunset</div>
                          <div className="font-semibold">{solarArc.sunsetLabel}</div>
                        </div>
                      </div>
                    </div>

                    {/* 24-Hour Activity Stacked Per-Device Chart */}
                    <div
                      className="rounded-3xl p-4 border space-y-2.5"
                      style={{ backgroundColor: tk.surface, borderColor: tk.border }}
                    >
                      <div className="flex items-end justify-between">
                        <div>
                          <div className="text-[14px] font-semibold">24-Hour Activity</div>
                          <div className="text-[11px]" style={{ color: tk.muted }}>
                            Minutes per hour by device
                          </div>
                        </div>
                        <span className="text-[12px] font-semibold tabular-nums" style={{ color: tk.accent }}>
                          {formatDuration(dashboard.total24h)}
                        </span>
                      </div>
                      <div className="h-24 flex items-end gap-1 pt-2">
                        {dashboard.hourly.map((_, hr) => {
                          const seriesOrder = [KEY_ZEB_THUNDER, KEY_NORD_BUDS, KEY_MAKPOWER];
                          const isDarkChart = themeMode !== 'day';
                          const totalHr = seriesOrder.reduce(
                            (sum, k) => sum + (dashboard.hourlyByDevice[k]?.[hr] ?? 0),
                            0,
                          );
                          return (
                            <div
                              key={hr}
                              title={`${hr}:00 · ${totalHr} min`}
                              className="flex-1 h-full flex flex-col justify-end gap-[1px]"
                            >
                              {totalHr <= 0 ? (
                                <div
                                  className="w-full rounded-sm"
                                  style={{ height: '6%', backgroundColor: tk.surfaceAlt }}
                                />
                              ) : (
                                seriesOrder.map((k) => {
                                  const m = dashboard.hourlyByDevice[k]?.[hr] ?? 0;
                                  if (m <= 0) return null;
                                  const segPct = Math.max(8, Math.round((m / maxHour) * 100));
                                  return (
                                    <div
                                      key={k}
                                      className="w-full rounded-[2px] transition-all"
                                      style={{
                                        height: `${segPct}%`,
                                        backgroundColor: getDeviceAccent(k, isDarkChart).primary,
                                      }}
                                    />
                                  );
                                })
                              )}
                            </div>
                          );
                        })}
                      </div>
                      <div className="flex items-center gap-3 flex-wrap pt-0.5">
                        {[
                          { key: KEY_ZEB_THUNDER, label: 'Zeb-Thunder' },
                          { key: KEY_NORD_BUDS, label: 'Buds Pro 3' },
                          { key: KEY_MAKPOWER, label: 'Makpower' },
                        ].map((s) => (
                          <div key={s.key} className="inline-flex items-center gap-1.5 text-[10px]" style={{ color: tk.textSec }}>
                            <span
                              className="w-2 h-2 rounded-full"
                              style={{ backgroundColor: getDeviceAccent(s.key, themeMode !== 'day').primary }}
                            />
                            {s.label}
                          </div>
                        ))}
                      </div>
                      <div className="flex justify-between text-[10px] tabular-nums" style={{ color: tk.muted }}>
                        <span>12 AM</span>
                        <span>6 AM</span>
                        <span>12 PM</span>
                        <span>6 PM</span>
                        <span>11 PM</span>
                      </div>
                    </div>

                    {/* Daily Listening Planner */}
                    <div
                      className="rounded-3xl p-4 border space-y-2"
                      style={{ backgroundColor: tk.surface, borderColor: tk.border }}
                    >
                      <div className="text-[14px] font-semibold mb-1">Daily Listening Planner</div>
                      {plannerSlots.map((slot) => (
                        <div
                          key={slot.name}
                          className="rounded-xl px-3 py-2.5 flex items-center justify-between text-[12px]"
                          style={{ backgroundColor: tk.surfaceAlt }}
                        >
                          <div>
                            <div className="font-semibold">{slot.name}</div>
                            <div className="text-[10px] tabular-nums" style={{ color: tk.muted }}>
                              {slot.window}
                            </div>
                          </div>
                          <span
                            className="font-semibold tabular-nums text-[11px]"
                            style={{ color: slot.mins > 0 ? tk.accent : tk.muted }}
                          >
                            {slot.mins > 0 ? `${slot.mins} min` : 'No sessions'}
                          </span>
                        </div>
                      ))}
                    </div>
                  </>
                )}

                {sectionTab === 'logs' && (
                  <>
                    <div className="flex items-center justify-between">
                      <div className="text-[15px] font-semibold">Recent Sessions</div>
                      <span
                        className="px-2 py-0.5 rounded-lg text-[10px] font-medium"
                        style={{ backgroundColor: tk.surfaceAlt, color: tk.muted }}
                      >
                        48h auto-delete
                      </span>
                    </div>

                    {sessions.length === 0 ? (
                      <div
                        className="rounded-2xl p-5 border space-y-1.5"
                        style={{ backgroundColor: tk.surface, borderColor: tk.border }}
                      >
                        <div className="text-[14px] font-semibold">No listening sessions yet</div>
                        <div className="text-[12px] leading-relaxed" style={{ color: tk.muted }}>
                          Use the Event Triggers on the right to simulate a real connect or disconnect. Every session clears automatically after 48 hours.
                        </div>
                      </div>
                    ) : (
                      sessions.map((log) => {
                        const isActive = log.endMs === null;
                        const isUnknown = !log.isKnown || log.deviceKey === KEY_UNKNOWN;
                        const isWired = log.connectionType === 'WIRED';
                        const dur = isActive ? Math.max(0, nowMs - log.startMs) : log.durationMs;
                        const logAccent = getDeviceAccent(log.deviceKey, themeMode !== 'day');
                        return (
                          <div
                            key={log.id}
                            className="rounded-2xl p-4 border space-y-2"
                            style={{
                              backgroundColor: tk.surface,
                              borderColor: isUnknown ? `${tk.text}44` : `${logAccent.primary}44`,
                            }}
                          >
                            <div className="flex items-center justify-between gap-2">
                              <span className="inline-flex items-center gap-2 text-[13px] font-semibold truncate">
                                <span
                                  className="w-2 h-2 rounded-full shrink-0"
                                  style={{ backgroundColor: logAccent.primary }}
                                />
                                <span className="truncate">
                                  {isUnknown ? 'Srikn, this is not your device' : log.deviceName}
                                </span>
                              </span>
                              <span
                                className="px-2 py-0.5 rounded-lg text-[10px] font-semibold shrink-0"
                                style={{
                                  backgroundColor: isActive ? logAccent.primary : logAccent.softBg,
                                  color: isActive ? logAccent.onPrimary : logAccent.primary,
                                }}
                              >
                                {isUnknown
                                  ? 'Unknown alert'
                                  : isActive
                                    ? 'Active'
                                    : formatDropReasonLabel(log.disconnectReasonProxy)}
                              </span>
                            </div>
                            <div className="flex justify-between text-[11px] tabular-nums" style={{ color: tk.muted }}>
                              <span>{formatTimestamp(log.startMs)}</span>
                              <span style={{ color: tk.textSec }}>Duration: {formatDuration(dur)}</span>
                            </div>
                            <div className="flex justify-between text-[11px] tabular-nums" style={{ color: tk.muted }}>
                              <span>{isWired ? WIRED_LABEL : formatSignalLabel(log.lastRssiDbm, false)}</span>
                              <span>Vol {log.avgVolumePct}% · 48h auto-delete</span>
                            </div>
                          </div>
                        );
                      })
                    )}
                  </>
                )}

                {sectionTab === 'diagnostics' && (
                  <>
                    <div className="text-[15px] font-semibold">Permissions &amp; Health</div>
                    {[
                      {
                        title: 'Bluetooth Access & Scan',
                        desc: 'Detects headphones, battery %, and RSSI without location tracking.',
                        ok: permBluetooth && btEnabled,
                        status: !permBluetooth ? 'Needed' : !btEnabled ? 'BT Off' : 'Ready',
                        icon: <Bluetooth className="w-4 h-4" />,
                        onClick: () => {
                          if (!permBluetooth) setPermBluetooth(true);
                          else setBtEnabled((v) => !v);
                        },
                      },
                      {
                        title: 'Notifications',
                        desc: 'Delivers connect/disconnect alerts when overlay is disabled.',
                        ok: permNotif,
                        status: permNotif ? 'Allowed' : 'Needed',
                        icon: <Bell className="w-4 h-4" />,
                        onClick: () => setPermNotif((v) => !v),
                      },
                      {
                        title: 'Screen Pop-Up Overlay',
                        desc: 'Shows the floating animated card over other apps.',
                        ok: permOverlay,
                        status: permOverlay ? 'Allowed' : 'Needed',
                        icon: <Layers className="w-4 h-4" />,
                        onClick: () => setPermOverlay((v) => !v),
                      },
                    ].map((p) => (
                      <div
                        key={p.title}
                        className="rounded-2xl p-3.5 border space-y-1.5 cursor-pointer"
                        style={{ backgroundColor: tk.surface, borderColor: p.ok ? tk.border : tk.warn }}
                        onClick={p.onClick}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <div className="flex items-center gap-2 min-w-0">
                            <span
                              className="w-7 h-7 rounded-lg flex items-center justify-center shrink-0"
                              style={{
                                backgroundColor: p.ok ? tk.accentSoft : tk.warnSoft,
                                color: p.ok ? tk.accent : tk.warn,
                              }}
                            >
                              {p.ok ? <CheckCircle2 className="w-4 h-4" /> : p.icon}
                            </span>
                            <span className="text-[13px] font-semibold truncate">{p.title}</span>
                          </div>
                          <span
                            className="px-2 py-0.5 rounded-lg text-[10px] font-semibold shrink-0"
                            style={{
                              backgroundColor: p.ok ? tk.accentSoft : tk.warnSoft,
                              color: p.ok ? tk.accent : tk.warn,
                            }}
                          >
                            {p.status}
                          </span>
                        </div>
                        <p className="text-[11px] leading-snug" style={{ color: tk.muted }}>
                          {p.desc}
                        </p>
                      </div>
                    ))}

                    <div
                      className="rounded-2xl p-3.5 border space-y-2"
                      style={{ backgroundColor: tk.surface, borderColor: tk.border }}
                    >
                      <div className="flex items-center justify-between text-[12px]">
                        <span className="inline-flex items-center gap-1.5 font-semibold">
                          <Volume2 className="w-4 h-4" style={{ color: tk.accent }} />
                          Media Volume
                        </span>
                        <span className="font-semibold tabular-nums" style={{ color: tk.accent }}>
                          {volumePct}%
                        </span>
                      </div>
                      <div className="flex items-center justify-between text-[12px]">
                        <span className="inline-flex items-center gap-1.5 font-semibold">
                          <Shield className="w-4 h-4" style={{ color: tk.muted }} />
                          Smart Device Memory
                        </span>
                        <span className="font-semibold" style={{ color: tk.accent }}>
                          Active
                        </span>
                      </div>
                      <p className="text-[10px] leading-snug" style={{ color: tk.muted }}>
                        Remembers your OnePlus Buds Pro 3, Zebronics Zeb-Thunder, and Makpower headset automatically—even if you rename them in phone settings.
                      </p>
                    </div>
                  </>
                )}
              </div>

              {/* Compact Bottom Half-Card Flash Pop-Up with Device-Tinted Glow, Badge, Border & Done Button */}
              {popup && (() => {
                const isDarkPop = themeMode !== 'day';
                const cardBg = isDarkPop ? '#0B0B0D' : '#FFFFFF';
                const baseDivider = isDarkPop ? '#2A2A30' : '#E5E5EA';
                const inkPrimary = isDarkPop ? '#FFFFFF' : '#000000';
                const inkSecondary = isDarkPop ? '#B8B8C2' : '#52525B';
                const subtleBg = isDarkPop ? '#1A1A1F' : '#F2F2F5';
                const popAccent = getDeviceAccent(popup.isUnknown ? KEY_UNKNOWN : popup.device.deviceKey, isDarkPop);
                const borderCol = popup.isUnknown ? baseDivider : `${popAccent.primary}70`;
                const solidBadge = popup.isUnknown || popup.isConnected;
                return (
                  <div
                    key={popup.id}
                    onClick={dismissPopup}
                    className="anim-backdrop-in absolute inset-0 bg-black/45 flex flex-col justify-end text-center"
                  >
                    <div
                      onClick={(e) => e.stopPropagation()}
                      className="anim-sheet-in w-full rounded-t-[28px] px-6 pt-3 pb-5 border-t border-x shadow-2xl flex flex-col items-center space-y-2.5"
                      style={{
                        backgroundColor: cardBg,
                        borderColor: borderCol,
                      }}
                    >
                      <div className="w-9 h-1 rounded-full" style={{ backgroundColor: baseDivider }} />

                      <span
                        className="px-3 py-1 rounded-[10px] text-[11px] font-semibold"
                        style={{
                          backgroundColor: solidBadge ? popAccent.primary : popAccent.softBg,
                          color: solidBadge ? popAccent.onPrimary : popAccent.primary,
                        }}
                      >
                        {popup.isUnknown ? 'Unknown Device' : popup.isConnected ? 'Connected' : 'Disconnected'}
                      </span>

                      <div className="space-y-0.5">
                        <div className="text-[18px] font-semibold leading-tight" style={{ color: inkPrimary }}>
                          {popup.isUnknown ? 'Srikn, this is not your device' : popup.device.displayName}
                        </div>
                        <div className="text-[11px]" style={{ color: inkSecondary }}>
                          {popup.isUnknown ? popup.device.displayName : popup.device.subtitle}
                        </div>
                      </div>

                      <div className="py-1 flex items-center justify-center">
                        <DeviceArtwork
                          device={popup.device}
                          active={popup.isConnected}
                          isDark={isDarkPop}
                          sizeClass="w-28 h-28"
                        />
                      </div>

                      <div className="w-full h-px" style={{ backgroundColor: baseDivider }} />

                      {popup.isConnected ? (
                        <div className="space-y-0.5 tabular-nums">
                          <div className="text-[12px] font-semibold" style={{ color: inkPrimary }}>
                            {popup.device.connectionType === 'WIRED'
                              ? `Wired audio · Volume ${popup.volumePct}%`
                              : popup.batteryPct !== null
                                ? `Battery ${popup.batteryPct}% · Volume ${popup.volumePct}%`
                                : `Battery not available · Volume ${popup.volumePct}%`}
                          </div>
                          <div className="text-[11px]" style={{ color: inkSecondary }}>
                            {formatSignalDetailed(
                              popup.lastRssiDbm,
                              popup.proximityTrend,
                              popup.device.connectionType === 'WIRED',
                            )}
                          </div>
                        </div>
                      ) : (
                        <div className="space-y-0.5 tabular-nums">
                          <div className="text-[12px] font-semibold" style={{ color: inkPrimary }}>
                            Session {formatDuration(popup.sessionDurationMs)} ·{' '}
                            {formatDropReasonLabel(popup.disconnectReasonProxy)}
                          </div>
                          <div className="text-[11px]" style={{ color: inkSecondary }}>
                            {popup.device.connectionType === 'WIRED'
                              ? WIRED_LABEL
                              : `Last signal: ${formatSignalLabel(popup.lastRssiDbm, false)}`}
                          </div>
                        </div>
                      )}

                      <div className="w-24 h-[3px] rounded-full overflow-hidden" style={{ backgroundColor: subtleBg }}>
                        <div
                          className="anim-dismiss-bar h-full w-full"
                          style={{
                            animationDuration: `${AUTO_DISMISS_MS}ms`,
                            backgroundColor: popAccent.primary,
                          }}
                        />
                      </div>

                      <button
                        type="button"
                        onClick={dismissPopup}
                        className="w-full h-11 rounded-[14px] text-[13px] font-semibold cursor-pointer transition-opacity hover:opacity-90"
                        style={{ backgroundColor: popAccent.primary, color: popAccent.onPrimary }}
                      >
                        Done
                      </button>
                    </div>
                  </div>
                );
              })()}
            </div>
          </div>
        </div>

        {/* RIGHT: Interactive Simulator & ZIP Explorer */}
        <div className="lg:col-span-7 space-y-4">
          <div className="flex items-center gap-1 p-1 bg-[#EBEEF2] rounded-lg overflow-x-auto">
            {(
              [
                ['events', 'Event Triggers'],
                ['matcher', 'Alias & Masked MAC'],
                ['tree', 'ZIP Contents'],
              ] as [InspectorTab, string][]
            ).map(([id, label]) => (
              <button
                key={id}
                type="button"
                onClick={() => setInspectorTab(id)}
                className={`px-3 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                  inspectorTab === id
                    ? 'bg-white text-[#0F172A] shadow-sm'
                    : 'text-[#475569] hover:text-[#0F172A]'
                }`}
              >
                {label}
              </button>
            ))}
          </div>

          {inspectorTab === 'events' && (
            <div className="rounded-xl bg-white border border-[#E2E8F0] p-5 space-y-5">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <label className="block space-y-1.5">
                  <div className="flex items-center justify-between text-xs font-medium text-[#0F172A]">
                    <span>Battery %</span>
                    <button
                      type="button"
                      onClick={() => setBatteryAvailable((v) => !v)}
                      className="text-[11px] font-medium text-[#0F766E] cursor-pointer"
                    >
                      {batteryAvailable ? `${batteryValue}%` : 'Unavailable'}
                    </button>
                  </div>
                  <input
                    type="range"
                    min={5}
                    max={100}
                    value={batteryValue}
                    disabled={!batteryAvailable}
                    onChange={(e) => setBatteryValue(Number(e.target.value))}
                    className="w-full accent-[#0F766E] disabled:opacity-40"
                  />
                </label>

                <label className="block space-y-1.5">
                  <div className="flex items-center justify-between text-xs font-medium text-[#0F172A]">
                    <span>Media Volume</span>
                    <span className="text-[11px] tabular-nums text-[#0F766E]">{volumePct}%</span>
                  </div>
                  <input
                    type="range"
                    min={0}
                    max={100}
                    value={volumePct}
                    onChange={(e) => setVolumePct(Number(e.target.value))}
                    className="w-full accent-[#0F766E]"
                  />
                </label>

                <label className="block space-y-1.5">
                  <div className="flex items-center justify-between text-xs font-medium text-[#0F172A]">
                    <span>Bluetooth Signal (RSSI)</span>
                    <button
                      type="button"
                      onClick={() => setRssiAvailable((v) => !v)}
                      className="text-[11px] font-medium text-[#0F766E] cursor-pointer"
                    >
                      {rssiAvailable ? `${rssiValue} dBm` : 'Unavailable'}
                    </button>
                  </div>
                  <input
                    type="range"
                    min={-96}
                    max={-42}
                    value={rssiValue}
                    disabled={!rssiAvailable}
                    onChange={(e) => setRssiValue(Number(e.target.value))}
                    className="w-full accent-[#0F766E] disabled:opacity-40"
                  />
                </label>

                <label className="flex items-center gap-2 text-xs font-medium text-[#334155] pt-5 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={wiredHasMic}
                    onChange={(e) => setWiredHasMic(e.target.checked)}
                    className="rounded accent-[#0F766E]"
                  />
                  Makpower wired headset has inline mic
                </label>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                <button
                  type="button"
                  onClick={() => simulateConnect(KEY_ZEB_THUNDER)}
                  className="h-10 px-3 rounded-lg bg-[#0F172A] text-white text-xs font-medium hover:bg-[#1E293B] cursor-pointer"
                >
                  Connect Zeb-Thunder
                </button>
                <button
                  type="button"
                  onClick={() => simulateDisconnect(KEY_ZEB_THUNDER, false)}
                  className="h-10 px-3 rounded-lg bg-[#EEF2F5] text-[#0F172A] text-xs font-medium hover:bg-[#E2E8F0] cursor-pointer"
                >
                  Disconnect Zeb-Thunder
                </button>

                <button
                  type="button"
                  onClick={() => simulateConnect(KEY_NORD_BUDS)}
                  className="h-10 px-3 rounded-lg bg-[#0F766E] text-white text-xs font-medium hover:bg-[#0D655E] cursor-pointer"
                >
                  Connect Nord Buds 3r (Masked MAC)
                </button>
                <button
                  type="button"
                  onClick={() => simulateDisconnect(KEY_NORD_BUDS, false)}
                  className="h-10 px-3 rounded-lg bg-[#EEF2F5] text-[#0F172A] text-xs font-medium hover:bg-[#E2E8F0] cursor-pointer"
                >
                  Disconnect Nord Buds 3r
                </button>

                <button
                  type="button"
                  onClick={() => simulateConnect(KEY_MAKPOWER)}
                  className="h-10 px-3 rounded-lg bg-[#334155] text-white text-xs font-medium hover:bg-[#1E293B] cursor-pointer"
                >
                  Plug in Makpower (Wired)
                </button>
                <button
                  type="button"
                  onClick={() => simulateDisconnect(KEY_MAKPOWER, true)}
                  className="h-10 px-3 rounded-lg bg-[#EEF2F5] text-[#0F172A] text-xs font-medium hover:bg-[#E2E8F0] cursor-pointer"
                >
                  Unplug Makpower
                </button>

                <button
                  type="button"
                  onClick={() => simulateConnect(KEY_UNKNOWN, 'JBL Tune 510BT', 'A4:77:33:90:1B:4E')}
                  className="h-10 px-3 rounded-lg bg-[#C2410C] text-white text-xs font-medium hover:bg-[#9A3412] cursor-pointer"
                >
                  Trigger Unknown Device Radar
                </button>
                <button
                  type="button"
                  onClick={simulateRssiSample}
                  className="h-10 px-3 rounded-lg border border-[#E2E8F0] text-[#0F172A] text-xs font-medium hover:bg-[#F8FAFC] cursor-pointer"
                >
                  Record RSSI Sample
                </button>
              </div>

              <div className="flex flex-wrap gap-2 pt-1 border-t border-[#E2E8F0]">
                <button
                  type="button"
                  onClick={simulateOrphanRecovery}
                  className="px-3 py-1.5 rounded-lg border border-[#E2E8F0] text-[11px] font-medium text-[#334155] hover:bg-[#F8FAFC] cursor-pointer"
                >
                  Simulate Restart Orphan Recovery
                </button>
                <button
                  type="button"
                  onClick={() => setPermOverlay((v) => !v)}
                  className="px-3 py-1.5 rounded-lg border border-[#E2E8F0] text-[11px] font-medium text-[#334155] hover:bg-[#F8FAFC] cursor-pointer"
                >
                  {permOverlay ? 'Test Overlay-Off Fallback Notification' : 'Re-enable Overlay Pop-Ups'}
                </button>
              </div>

              {lifecycleNote && (
                <p className="text-xs font-medium text-[#0F766E]">{lifecycleNote}</p>
              )}
            </div>
          )}

          {inspectorTab === 'matcher' && (
            <div className="rounded-xl bg-white border border-[#E2E8F0] p-5 space-y-4">
              <div className="space-y-1">
                <h3 className="text-sm font-semibold text-[#0F172A]">
                  Alias-First &amp; Masked MAC Matcher
                </h3>
                <p className="text-xs text-[#475569]">
                  Matches &ldquo;Buds Pro 3&rdquo; / &ldquo;OnePlus Nord Buds 3r&rdquo; safely even when Android masks MAC IDs as <span className="font-mono">02:00:00:00:00:00</span>.
                </p>
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <label className="block space-y-1 text-xs font-medium text-[#334155]">
                  <span>Bluetooth Name / Alias</span>
                  <input
                    type="text"
                    value={matcherName}
                    onChange={(e) => setMatcherName(e.target.value)}
                    className="w-full px-3 py-2 text-xs rounded-lg border border-[#E2E8F0] text-[#0F172A]"
                  />
                </label>
                <label className="block space-y-1 text-xs font-medium text-[#334155]">
                  <span>MAC Address (can be masked)</span>
                  <input
                    type="text"
                    value={matcherMac}
                    onChange={(e) => setMatcherMac(e.target.value)}
                    className="w-full px-3 py-2 text-xs font-mono rounded-lg border border-[#E2E8F0] text-[#0F172A]"
                  />
                </label>
              </div>
              <label className="flex items-center gap-2 text-xs text-[#334155] cursor-pointer">
                <input
                  type="checkbox"
                  checked={autoBindEnabled}
                  onChange={(e) => setAutoBindEnabled(e.target.checked)}
                  className="accent-[#0F766E]"
                />
                Auto-bind unmasked MAC address on match
              </label>
              <button
                type="button"
                onClick={handleRunMatcher}
                className="h-9 px-4 rounded-lg bg-[#0F172A] text-white text-xs font-medium hover:bg-[#1E293B] cursor-pointer"
              >
                Run Match &amp; Show Pop-Up
              </button>
              {lastMatch && (
                <div className="rounded-lg bg-[#F8FAFC] border border-[#E2E8F0] p-3 text-xs text-[#334155] space-y-1">
                  <div>
                    Result:{' '}
                    <strong className="text-[#0F172A]">
                      {lastMatch.isUnknown ? 'Srikn, this is not your device' : lastMatch.device.displayName}
                    </strong>
                  </div>
                  <div>
                    Matched by: <span className="font-mono">{lastMatch.matchedBy}</span> · Masked MAC:{' '}
                    <span className="font-mono">{String(lastMatch.macMaskedByAndroid)}</span>
                  </div>
                </div>
              )}
            </div>
          )}

          {inspectorTab === 'tree' && (
            <div className="rounded-xl bg-white border border-[#E2E8F0] max-h-[540px] overflow-y-auto divide-y divide-[#F1F5F9]">
              {groupedTree.map(([folder, items]) => {
                const open = expandedFolders[folder] ?? false;
                return (
                  <div key={folder}>
                    <button
                      type="button"
                      onClick={() =>
                        setExpandedFolders((prev) => ({ ...prev, [folder]: !open }))
                      }
                      className="w-full px-4 py-2.5 flex items-center gap-2 text-left hover:bg-[#F8FAFC] cursor-pointer"
                    >
                      <ChevronRight
                        className={`w-3.5 h-3.5 text-[#64748B] transition-transform ${
                          open ? 'rotate-90' : ''
                        }`}
                      />
                      <Folder className="w-3.5 h-3.5 text-[#0F766E]" />
                      <span className="text-xs font-mono text-[#0F172A] truncate">{folder}</span>
                      <span className="ml-auto text-[11px] text-[#64748B] tabular-nums">
                        {items.length}
                      </span>
                    </button>
                    {open && (
                      <div className="pb-1.5">
                        {items.map((entry) => {
                          const isPng = entry.name.endsWith('.png');
                          return (
                            <button
                              key={entry.path}
                              type="button"
                              disabled={!entry.selectablePath}
                              onClick={() => {
                                if (entry.selectablePath) onSelectSourceFile(entry.selectablePath);
                              }}
                              className="w-full pl-10 pr-4 py-1.5 flex items-center justify-between text-left hover:bg-[#F8FAFC] disabled:opacity-75 cursor-pointer"
                            >
                              <span className="inline-flex items-center gap-2 text-xs font-mono text-[#334155] truncate">
                                {isPng ? (
                                  <FileImage className="w-3.5 h-3.5 text-[#0F766E] shrink-0" />
                                ) : (
                                  <FileCode2 className="w-3.5 h-3.5 text-[#64748B] shrink-0" />
                                )}
                                {entry.name}
                              </span>
                              <span className="text-[11px] text-[#64748B] tabular-nums shrink-0">
                                {entry.meta}
                              </span>
                            </button>
                          );
                        })}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </div>
    </section>
  );
}
