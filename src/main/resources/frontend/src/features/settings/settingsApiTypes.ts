export type SystemSettingsMap = Record<string, string>;

export interface SystemMetricsResponse {
    cpuUsage: number;
    memory: MemoryInfo;
    gpu: GpuInfo | null;
}

export interface MemoryInfo {
    usedMb: number;
    totalMb: number;
    usagePercent: number;
}

export interface GpuInfo {
    name: string;
    usagePercent: number;
    usedMb: number;
    totalMb: number;
    temperature: number;
}
