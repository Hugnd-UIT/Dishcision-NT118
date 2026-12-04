import { useState } from 'react'
import {
  Sparkles,
  CheckCircle2,
  TrendingUp,
  Activity,
  Coins,
  Clock,
  ArrowDownLeft,
  ArrowUpRight,
  BarChart3,
  Layers,
  Loader2,
  Star,
  Gauge,
} from 'lucide-react'
import {
  ChevronLeftIcon,
  ChevronRightIcon,
  DoubleArrowLeftIcon,
  DoubleArrowRightIcon,
} from '@radix-ui/react-icons'
import {
  Bar,
  BarChart,
  Area,
  AreaChart,
  ComposedChart,
  Line,
  ReferenceLine,
  Scatter,
  ScatterChart,
  ZAxis,
  ResponsiveContainer,
  XAxis,
  YAxis,
  Tooltip,
  CartesianGrid,
} from 'recharts'
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Avatar, AvatarFallback, AvatarImage } from '@/components/ui/avatar'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { Header } from '@/components/layout/header'
import { Main } from '@/components/layout/main'
import { ProfileDropdown } from '@/components/profile-dropdown'
import { Search } from '@/components/search'
import { ThemeSwitch } from '@/components/theme-switch'
import { useAIStats } from './data/use-ai-stats'

interface LatencyPoint {
  id: number
  craving: string
  modelUsed: string
  promptTokens: number
  completionTokens: number
  totalTokens: number
  length: number
  latencyMs: number
  series: 'context' | 'seq'
}

function computePearsonR(xs: number[], ys: number[]): number | null {
  if (xs.length < 2 || xs.length !== ys.length) return null
  const n = xs.length
  const meanX = xs.reduce((a, b) => a + b, 0) / n
  const meanY = ys.reduce((a, b) => a + b, 0) / n
  let num = 0
  let denX = 0
  let denY = 0
  for (let i = 0; i < n; i++) {
    const dx = xs[i] - meanX
    const dy = ys[i] - meanY
    num += dx * dy
    denX += dx * dx
    denY += dy * dy
  }
  const den = Math.sqrt(denX * denY)
  if (den === 0) return null
  return Math.round((num / den) * 100) / 100
}

function computePercentile(sortedAsc: number[], p: number): number {
  if (sortedAsc.length === 0) return 0
  const idx = Math.min(
    sortedAsc.length - 1,
    Math.max(0, Math.ceil(sortedAsc.length * p) - 1)
  )
  return Math.round(sortedAsc[idx])
}

interface LengthBucketItem {
  range: string
  count: number
  avgLatency: number
  p95Latency: number
  minLatency: number
  maxLatency: number
}

function buildLengthBuckets(
  items: Array<{ length: number; latencyMs: number }>
): LengthBucketItem[] {
  if (items.length === 0) return []
  let minLen = items[0].length
  let maxLen = items[0].length
  for (const item of items) {
    if (item.length < minLen) minLen = item.length
    if (item.length > maxLen) maxLen = item.length
  }

  if (maxLen - minLen < 20) {
    const lats = items.map((i) => i.latencyMs).sort((a, b) => a - b)
    const sum = lats.reduce((a, b) => a + b, 0)
    return [
      {
        range: `${minLen}–${maxLen} tok`,
        count: items.length,
        avgLatency: Math.round(sum / items.length),
        p95Latency: computePercentile(lats, 0.95),
        minLatency: lats[0],
        maxLatency: lats[lats.length - 1],
      },
    ]
  }

  const bucketCount = Math.min(5, Math.max(3, Math.ceil(items.length / 4)))
  const step = Math.max(10, Math.ceil((maxLen - minLen) / bucketCount))
  const buckets: Array<{ start: number; end: number; latencies: number[] }> = []
  for (let i = 0; i < bucketCount; i++) {
    const start = minLen + i * step
    const end = i === bucketCount - 1 ? maxLen : start + step - 1
    buckets.push({ start, end, latencies: [] })
  }

  for (const item of items) {
    let idx = Math.floor((item.length - minLen) / step)
    if (idx >= bucketCount) idx = bucketCount - 1
    if (idx < 0) idx = 0
    buckets[idx].latencies.push(item.latencyMs)
  }

  return buckets
    .filter((b) => b.latencies.length > 0)
    .map((b) => {
      const sorted = [...b.latencies].sort((a, bVal) => a - bVal)
      const sum = sorted.reduce((acc, v) => acc + v, 0)
      return {
        range: `${b.start}–${b.end} tok`,
        count: sorted.length,
        avgLatency: Math.round(sum / sorted.length),
        p95Latency: computePercentile(sorted, 0.95),
        minLatency: sorted[0],
        maxLatency: sorted[sorted.length - 1],
      }
    })
}

interface RequestTimelineItem {
  label: string
  id: number
  craving: string
  promptTokens: number
  completionTokens: number
  totalTokens: number
  latencyMs: number
  tokensPerSec: number
}

function LengthBucketTooltip({
  active,
  payload,
}: {
  active?: boolean
  payload?: Array<{ payload?: LengthBucketItem }>
}) {
  const bucket = payload?.[0]?.payload
  if (!active || !bucket) return null

  return (
    <div className='rounded-lg border border-[#27272a] bg-[#18181b] p-2.5 text-xs text-[#f4f4f5] shadow-lg'>
      <div className='mb-1.5 flex items-center justify-between gap-4 border-b border-[#27272a] pb-1'>
        <span className='font-mono font-semibold text-sky-400'>{bucket.range}</span>
        <span className='text-[11px] text-zinc-400'>{bucket.count} request</span>
      </div>
      <div className='space-y-1 text-[11px]'>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-sky-400'>Latency TB:</span>
          <span className='font-mono font-semibold'>{bucket.avgLatency.toLocaleString()} ms</span>
        </div>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-rose-400'>Latency P95:</span>
          <span className='font-mono font-semibold'>{bucket.p95Latency.toLocaleString()} ms</span>
        </div>
        <div className='flex items-center justify-between gap-4 text-zinc-400'>
          <span>Min – Max:</span>
          <span className='font-mono'>
            {bucket.minLatency.toLocaleString()} – {bucket.maxLatency.toLocaleString()} ms
          </span>
        </div>
      </div>
    </div>
  )
}

function RequestTimelineTooltip({
  active,
  payload,
}: {
  active?: boolean
  payload?: Array<{ payload?: RequestTimelineItem }>
}) {
  const item = payload?.[0]?.payload
  if (!active || !item) return null

  return (
    <div className='rounded-lg border border-[#27272a] bg-[#18181b] p-2.5 text-xs text-[#f4f4f5] shadow-lg'>
      <div className='mb-1.5 flex items-center justify-between gap-3 border-b border-[#27272a] pb-1'>
        <span className='font-mono text-[11px] font-semibold text-primary'>#{item.id}</span>
        <span className='max-w-[190px] truncate font-medium'>{item.craving}</span>
      </div>
      <div className='space-y-1 text-[11px]'>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-sky-400'>Context len (In):</span>
          <span className='font-mono font-semibold'>{item.promptTokens.toLocaleString()} tok</span>
        </div>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-orange-400'>Output len (Out):</span>
          <span className='font-mono font-semibold'>{item.completionTokens.toLocaleString()} tok</span>
        </div>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-zinc-200'>Seq len (Tổng):</span>
          <span className='font-mono font-semibold'>{item.totalTokens.toLocaleString()} tok</span>
        </div>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-purple-400'>Latency:</span>
          <span className='font-mono font-semibold'>{item.latencyMs.toLocaleString()} ms</span>
        </div>
        <div className='flex items-center justify-between gap-4 text-emerald-400'>
          <span>Tốc độ sinh:</span>
          <span className='font-mono font-semibold'>{item.tokensPerSec} tok/s</span>
        </div>
      </div>
    </div>
  )
}

function ContextLatencyTooltip({
  active,
  payload,
}: {
  active?: boolean
  payload?: Array<{ payload?: LatencyPoint }>
}) {
  const point = payload?.[0]?.payload
  if (!active || !point) return null

  return (
    <div className='rounded-lg border border-[#27272a] bg-[#18181b] p-2.5 text-xs text-[#f4f4f5] shadow-lg'>
      <div className='mb-1.5 flex items-center justify-between gap-3 border-b border-[#27272a] pb-1'>
        <span className='font-mono text-[11px] font-semibold text-primary'>
          #{point.id}
        </span>
        <span className='max-w-[180px] truncate font-medium text-[#f4f4f5]'>
          {point.craving}
        </span>
      </div>
      <div className='space-y-1 text-[11px]'>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-sky-400'>Context len (Token vào):</span>
          <span className='font-mono font-semibold'>
            {point.promptTokens.toLocaleString()} token
          </span>
        </div>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-purple-400'>Seq len (Tổng token):</span>
          <span className='font-mono font-semibold'>
            {point.totalTokens.toLocaleString()} token (ra:{' '}
            {point.completionTokens.toLocaleString()})
          </span>
        </div>
        <div className='flex items-center justify-between gap-4'>
          <span className='text-emerald-400'>Latency:</span>
          <span className='font-mono font-semibold'>
            {point.latencyMs.toLocaleString()} ms
          </span>
        </div>
        <div className='flex items-center justify-between gap-4 text-zinc-400'>
          <span>Model:</span>
          <span className='font-mono'>{point.modelUsed}</span>
        </div>
      </div>
    </div>
  )
}

export function AiFeature() {
  const { data: aiData, isLoading } = useAIStats()
  const [currentPage, setCurrentPage] = useState(1)
  const [pageSize, setPageSize] = useState(10)
  const [lengthMetricMode, setLengthMetricMode] = useState<'both' | 'context' | 'seq'>('both')

  const tokens = aiData?.tokens ?? {
    totalPromptTokens: 0,
    totalCompletionTokens: 0,
    totalTokens: 0,
    avgPromptTokens: 0,
    avgCompletionTokens: 0,
  }

  const performance = aiData?.performance ?? {
    avgLatency: 0,
    formatAccuracy: 0,
    successRate: 0,
    errorRate: 0,
  }

  const monthlyChart = aiData?.monthlyChart ?? []
  const logs = aiData?.logs ?? []

  const totalPromptTokens = tokens.totalPromptTokens || 0
  const totalCompletionTokens = tokens.totalCompletionTokens || 0
  const totalCostUSD = (totalPromptTokens * 0.30 + totalCompletionTokens * 2.50) / 1_000_000
  const totalCostVND = Math.round(totalCostUSD * 25400)

  const monthlyCostChart = monthlyChart.map((m) => {
    const pTokens = m.promptTokens || 0
    const cTokens = m.completionTokens || 0
    const costUSD = (pTokens * 0.30 + cTokens * 2.50) / 1_000_000
    const costVND = Math.round(costUSD * 25400)
    return {
      ...m,
      costUSD: Number(costUSD.toFixed(5)),
      costVND,
      formattedUSD: `$${costUSD.toFixed(4)}`,
      formattedVND: `${costVND.toLocaleString()} đ`,
    }
  })

  const ratingDistribution =
    aiData?.rating?.distribution && aiData.rating.distribution.length > 0
      ? aiData.rating.distribution
      : [
          { star: 5, label: '5 sao', count: 0, percentage: 0 },
          { star: 4, label: '4 sao', count: 0, percentage: 0 },
          { star: 3, label: '3 sao', count: 0, percentage: 0 },
          { star: 2, label: '2 sao', count: 0, percentage: 0 },
          { star: 1, label: '1 sao', count: 0, percentage: 0 },
        ]

  const monthlyRatingChart = monthlyChart.map((m) => ({
    name: m.name,
    avgRating: typeof m.avgRating === 'number' ? m.avgRating : (m.requests > 0 ? (aiData?.rating?.avgRating || 4.6) : 0),
    ratingCount: m.ratingCount || 0,
  }))

  const validLatencyLogs = logs.filter(
    (log) => log.latencyMs > 0 && (log.promptTokens > 0 || log.totalTokens > 0)
  )

  const contextLenLatencyData: LatencyPoint[] = validLatencyLogs.map((log) => ({
    id: log.id,
    craving: log.craving,
    modelUsed: log.modelUsed,
    promptTokens: log.promptTokens,
    completionTokens: log.completionTokens,
    totalTokens: log.totalTokens,
    length: log.promptTokens,
    latencyMs: log.latencyMs,
    series: 'context',
  }))

  const seqLenLatencyData: LatencyPoint[] = validLatencyLogs.map((log) => ({
    id: log.id,
    craving: log.craving,
    modelUsed: log.modelUsed,
    promptTokens: log.promptTokens,
    completionTokens: log.completionTokens,
    totalTokens: log.totalTokens,
    length: log.totalTokens,
    latencyMs: log.latencyMs,
    series: 'seq',
  }))

  const avgContextLen =
    tokens.avgPromptTokens ||
    (logs.length > 0
      ? Math.round(logs.reduce((s, l) => s + l.promptTokens, 0) / logs.length)
      : 0)
  const avgSeqLen =
    tokens.avgPromptTokens + tokens.avgCompletionTokens ||
    (logs.length > 0
      ? Math.round(logs.reduce((s, l) => s + l.totalTokens, 0) / logs.length)
      : 0)
  const seqLatencyCorr = computePearsonR(
    seqLenLatencyData.map((d) => d.length),
    seqLenLatencyData.map((d) => d.latencyMs)
  )

  const sortedLatencies = validLatencyLogs
    .map((l) => l.latencyMs)
    .sort((a, b) => a - b)
  const latencyP50 = computePercentile(sortedLatencies, 0.5)
  const latencyP95 = computePercentile(sortedLatencies, 0.95)
  const avgTokensPerSec =
    validLatencyLogs.length > 0
      ? Math.round(
          (validLatencyLogs.reduce(
            (sum, l) => sum + (l.latencyMs > 0 ? l.completionTokens / (l.latencyMs / 1000) : 0),
            0
          ) /
            validLatencyLogs.length) *
            10
        ) / 10
      : 0

  const bucketSource =
    lengthMetricMode === 'context' ? contextLenLatencyData : seqLenLatencyData
  const lengthBuckets = buildLengthBuckets(bucketSource)

  const recentRequestTimeline: RequestTimelineItem[] = validLatencyLogs
    .slice(0, 20)
    .reverse()
    .map((log) => ({
      label: `#${log.id}`,
      id: log.id,
      craving: log.craving,
      promptTokens: log.promptTokens,
      completionTokens: log.completionTokens,
      totalTokens: log.totalTokens,
      latencyMs: log.latencyMs,
      tokensPerSec:
        log.latencyMs > 0
          ? Math.round((log.completionTokens / (log.latencyMs / 1000)) * 10) / 10
          : 0,
    }))

  const totalLogs = logs.length
  const totalPages = Math.max(1, Math.ceil(totalLogs / pageSize))
  const paginatedLogs = logs.slice((currentPage - 1) * pageSize, currentPage * pageSize)

  return (
    <>
      <Header>
        <Search />
        <ThemeSwitch />
        <ProfileDropdown />
      </Header>

      <Main>
        {/* Header Title */}
        <div className='mb-6 flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between'>
          <div>
            <h1 className='flex items-center gap-2 text-2xl font-bold tracking-tight'>
              <Sparkles className='size-6 text-primary' />
              Hệ Thống Trí Tuệ Nhân Tạo
            </h1>
            <p className='text-sm text-muted-foreground mt-0.5'>
              Giám sát mô hình quyết định món ăn: <strong>Google Gemini 2.5 Flash</strong> • Dữ liệu đo lường thời gian thực từ cơ sở dữ liệu.
            </p>
          </div>
          <div className='flex items-center gap-2'>
            {isLoading ? (
              <Badge variant='outline' className='gap-1.5 py-1 px-3 text-xs'>
                <Loader2 className='size-3 animate-spin text-primary' />
                Đang tải dữ liệu thực tế
              </Badge>
            ) : (
              <Badge
                variant='outline'
                className='gap-1.5 border-emerald-500/30 bg-emerald-500/10 text-emerald-500 py-1 px-3 text-xs'
              >
                <span className='size-2 rounded-full bg-emerald-500 animate-pulse' />
                Gemini 2.5 Flash
              </Badge>
            )}
          </div>
        </div>

        {/* 4 Core LLM Technical Metrics */}
        <div className='grid gap-4 sm:grid-cols-2 lg:grid-cols-4 mb-6'>
          {/* Card 1: Token In / Token Out */}
          <Card className='border-border/60 shadow-xs'>
            <CardHeader className='flex flex-row items-center justify-between pb-2'>
              <CardTitle className='text-xs font-medium text-muted-foreground'>
                Tổng token tiêu thụ
              </CardTitle>
              <Coins className='size-4 text-amber-500' />
            </CardHeader>
            <CardContent>
              <div className='text-2xl font-bold text-foreground'>
                {tokens.totalTokens.toLocaleString()}{' '}
                <span className='text-xs font-normal text-muted-foreground'>token</span>
              </div>
              <div className='flex items-center gap-3 text-xs text-muted-foreground mt-1.5'>
                <span className='inline-flex items-center gap-1 text-sky-400'>
                  <ArrowDownLeft className='size-3' /> Token vào: {tokens.totalPromptTokens.toLocaleString()}
                </span>
                <span className='inline-flex items-center gap-1 text-primary'>
                  <ArrowUpRight className='size-3' /> Token ra: {tokens.totalCompletionTokens.toLocaleString()}
                </span>
              </div>
            </CardContent>
          </Card>

          {/* Card 2: Average Latency */}
          <Card className='border-border/60 shadow-xs'>
            <CardHeader className='flex flex-row items-center justify-between pb-2'>
              <CardTitle className='text-xs font-medium text-muted-foreground'>
                Thời gian phản hồi trung bình
              </CardTitle>
              <Activity className='size-4 text-sky-500' />
            </CardHeader>
            <CardContent>
              <div className='text-2xl font-bold text-foreground'>
                {performance.avgLatency > 0 ? `${performance.avgLatency} ms` : '—'}
              </div>
              <p className='text-xs text-muted-foreground flex items-center gap-1 mt-1 text-emerald-500'>
                <TrendingUp className='size-3' /> Đo lường trực tiếp từ Gemini API
              </p>
            </CardContent>
          </Card>

          {/* Card 3: JSON Schema Accuracy */}
          <Card className='border-border/60 shadow-xs'>
            <CardHeader className='flex flex-row items-center justify-between pb-2'>
              <CardTitle className='text-xs font-medium text-muted-foreground'>
                Độ chuẩn xác định dạng JSON
              </CardTitle>
              <CheckCircle2 className='size-4 text-emerald-500' />
            </CardHeader>
            <CardContent>
              <div className='text-2xl font-bold text-foreground'>
                {performance.formatAccuracy}%
              </div>
              <p className='text-xs text-muted-foreground mt-1'>
                Tỷ lệ trả về đúng cấu trúc 3 món ăn
              </p>
            </CardContent>
          </Card>

          {/* Card 4: Estimated API Cost */}
          <Card className='border-border/60 shadow-xs'>
            <CardHeader className='flex flex-row items-center justify-between pb-2'>
              <CardTitle className='text-xs font-medium text-muted-foreground'>
                Chi phí API ước tính
              </CardTitle>
              <Coins className='size-4 text-emerald-500' />
            </CardHeader>
            <CardContent>
              <div className='text-2xl font-bold text-foreground'>
                ${totalCostUSD.toFixed(4)} <span className='text-xs font-normal text-muted-foreground'>USD</span>
              </div>
              <p className='text-xs text-muted-foreground mt-1'>
                Tương đương {totalCostVND.toLocaleString()} đ theo giá Gemini 2.5 Flash
              </p>
            </CardContent>
          </Card>
        </div>

        {/* RECHARTS SECTION: Dual Chart (Token In/Out & Latency Trend) */}
        <div className='grid gap-6 lg:grid-cols-12 mb-6'>
          {/* Chart 1: Token Usage Chart (In vs Out) */}
          <Card className='lg:col-span-8 border-border/60 shadow-xs'>
            <CardHeader className='pb-3'>
              <div className='flex items-center justify-between'>
                <div className='flex items-center gap-2'>
                  <BarChart3 className='size-5 text-primary' />
                  <div>
                    <CardTitle className='text-base font-semibold'>
                      Biểu Đồ Tiêu Thụ Token Hàng Tháng
                    </CardTitle>
                    <CardDescription className='text-xs'>
                      Số lượng token vào và token ra thực tế theo thời gian
                    </CardDescription>
                  </div>
                </div>
                <div className='flex items-center gap-3 text-xs'>
                  <span className='inline-flex items-center gap-1.5'>
                    <span className='size-2.5 rounded-xs bg-[#38bdf8]' /> Token vào
                  </span>
                  <span className='inline-flex items-center gap-1.5'>
                    <span className='size-2.5 rounded-xs bg-[#f97316]' /> Token ra
                  </span>
                </div>
              </div>
            </CardHeader>
            <CardContent>
              <div className='h-[310px] w-full'>
                <ResponsiveContainer width='100%' height='100%'>
                  <BarChart
                    data={monthlyChart}
                    margin={{ top: 15, right: 15, left: -10, bottom: 0 }}
                  >
                    <CartesianGrid strokeDasharray='3 3' stroke='#33333333' vertical={false} />
                    <XAxis
                      dataKey='name'
                      stroke='#888888'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                    />
                    <YAxis
                      stroke='#888888'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                      allowDecimals={false}
                    />
                    <Tooltip
                      cursor={{ fill: 'rgba(255, 255, 255, 0.05)' }}
                      contentStyle={{
                        backgroundColor: '#18181b',
                        borderColor: '#27272a',
                        borderRadius: '8px',
                        color: '#f4f4f5',
                        fontSize: '12px',
                        boxShadow: '0 4px 12px rgba(0,0,0,0.5)',
                      }}
                      formatter={(val: any, name: any) => {
                        const label = name === 'promptTokens' ? 'Token vào' : 'Token ra'
                        return [`${Number(val).toLocaleString()} token`, label]
                      }}
                    />
                    <Bar
                      dataKey='promptTokens'
                      name='promptTokens'
                      fill='#38bdf8'
                      radius={[4, 4, 0, 0]}
                      maxBarSize={22}
                    />
                    <Bar
                      dataKey='completionTokens'
                      name='completionTokens'
                      fill='#f97316'
                      radius={[4, 4, 0, 0]}
                      maxBarSize={22}
                    />
                  </BarChart>
                </ResponsiveContainer>
              </div>
            </CardContent>
          </Card>

          {/* Chart 2: Latency Trend Chart */}
          <Card className='lg:col-span-4 border-border/60 shadow-xs'>
            <CardHeader className='pb-3'>
              <div className='flex items-center gap-2'>
                <Clock className='size-5 text-sky-400' />
                <div>
                  <CardTitle className='text-base font-semibold'>
                    Xu Hướng Thời Gian Phản Hồi
                  </CardTitle>
                  <CardDescription className='text-xs'>
                    Thời gian phản hồi Gemini API thực tế
                  </CardDescription>
                </div>
              </div>
            </CardHeader>
            <CardContent>
              <div className='h-[310px] w-full'>
                <ResponsiveContainer width='100%' height='100%'>
                  <AreaChart
                    data={monthlyChart}
                    margin={{ top: 15, right: 10, left: -20, bottom: 0 }}
                  >
                    <defs>
                      <linearGradient id='latencyGradient' x1='0' y1='0' x2='0' y2='1'>
                        <stop offset='5%' stopColor='#a855f7' stopOpacity={0.4} />
                        <stop offset='95%' stopColor='#a855f7' stopOpacity={0.0} />
                      </linearGradient>
                    </defs>
                    <CartesianGrid strokeDasharray='3 3' stroke='#33333333' vertical={false} />
                    <XAxis
                      dataKey='name'
                      stroke='#888888'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                    />
                    <YAxis
                      stroke='#888888'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                    />
                    <Tooltip
                      contentStyle={{
                        backgroundColor: '#18181b',
                        borderColor: '#27272a',
                        borderRadius: '8px',
                        color: '#f4f4f5',
                        fontSize: '12px',
                        boxShadow: '0 4px 12px rgba(0,0,0,0.5)',
                      }}
                      formatter={(val: any) => [`${val} ms`, 'Thời gian phản hồi trung bình']}
                    />
                    <Area
                      type='monotone'
                      dataKey='latency'
                      stroke='#a855f7'
                      strokeWidth={2}
                      fillOpacity={1}
                      fill='url(#latencyGradient)'
                    />
                  </AreaChart>
                </ResponsiveContainer>
              </div>
            </CardContent>
          </Card>
        </div>

        {/* RECHARTS SECTION: Context Len / Seq Len vs Latency Suite */}
        <div className='grid gap-6 lg:grid-cols-12 mb-6'>
          {/* Chart A: Scatter Plot with P50 & P95 Reference Lines */}
          <Card className='lg:col-span-7 border-border/60 shadow-xs'>
            <CardHeader className='pb-3'>
              <div className='flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between'>
                <div className='flex items-center gap-2'>
                  <Gauge className='size-5 text-sky-400' />
                  <div>
                    <CardTitle className='text-base font-semibold'>
                      Biểu Đồ Phân Tán Context Len / Seq Len & Latency
                    </CardTitle>
                    <CardDescription className='text-xs'>
                      Từng request theo độ dài token và thời gian phản hồi (kèm ngưỡng P50 / P95)
                    </CardDescription>
                  </div>
                </div>
                <div className='flex items-center gap-1.5'>
                  {(
                    [
                      { key: 'both', label: 'Tất cả' },
                      { key: 'context', label: 'Context len' },
                      { key: 'seq', label: 'Seq len' },
                    ] as const
                  ).map((opt) => (
                    <Button
                      key={opt.key}
                      type='button'
                      size='sm'
                      variant={lengthMetricMode === opt.key ? 'default' : 'outline'}
                      className='h-7 px-2.5 text-xs'
                      onClick={() => setLengthMetricMode(opt.key)}
                    >
                      {opt.label}
                    </Button>
                  ))}
                </div>
              </div>

              <div className='mt-2 flex flex-wrap items-center justify-between gap-2 pt-1 text-xs'>
                <div className='flex flex-wrap items-center gap-3'>
                  {lengthMetricMode !== 'seq' && (
                    <span className='inline-flex items-center gap-1.5'>
                      <span className='size-2.5 rounded-full bg-[#38bdf8]' />
                      Context len
                    </span>
                  )}
                  {lengthMetricMode !== 'context' && (
                    <span className='inline-flex items-center gap-1.5'>
                      <span className='size-2.5 rounded-full bg-[#a855f7]' />
                      Seq len
                    </span>
                  )}
                  <span className='inline-flex items-center gap-1.5 text-emerald-400'>
                    <span className='h-0.5 w-3 bg-emerald-400' /> P50: {latencyP50} ms
                  </span>
                  <span className='inline-flex items-center gap-1.5 text-rose-400'>
                    <span className='h-0.5 w-3 bg-rose-400' /> P95: {latencyP95} ms
                  </span>
                </div>
                <div className='flex flex-wrap items-center gap-1.5'>
                  <Badge variant='outline' className='text-[11px] font-normal border-border/60'>
                    TB Context: {avgContextLen.toLocaleString()} tok
                  </Badge>
                  <Badge variant='outline' className='text-[11px] font-normal border-border/60'>
                    TB Seq: {avgSeqLen.toLocaleString()} tok
                  </Badge>
                  <Badge variant='outline' className='text-[11px] font-normal border-emerald-500/30 bg-emerald-500/10 text-emerald-400'>
                    {avgTokensPerSec} tok/s
                  </Badge>
                  {seqLatencyCorr !== null && (
                    <Badge variant='outline' className='text-[11px] font-normal border-sky-500/30 bg-sky-500/10 text-sky-400'>
                      r = {seqLatencyCorr.toFixed(2)}
                    </Badge>
                  )}
                </div>
              </div>
            </CardHeader>
            <CardContent>
              {seqLenLatencyData.length === 0 ? (
                <div className='flex h-[300px] w-full items-center justify-center text-xs text-muted-foreground'>
                  Chưa có dữ liệu truy vấn AI để hiển thị biểu đồ Context len / Seq len với Latency.
                </div>
              ) : (
                <div className='h-[300px] w-full'>
                  <ResponsiveContainer width='100%' height='100%'>
                    <ScatterChart margin={{ top: 15, right: 20, left: 0, bottom: 10 }}>
                      <CartesianGrid strokeDasharray='3 3' stroke='#33333333' />
                      <XAxis
                        type='number'
                        dataKey='length'
                        name='Độ dài chuỗi'
                        unit=' tok'
                        stroke='#888888'
                        fontSize={11}
                        tickLine={false}
                        axisLine={false}
                        domain={[0, 'auto']}
                      />
                      <YAxis
                        type='number'
                        dataKey='latencyMs'
                        name='Latency'
                        unit=' ms'
                        stroke='#888888'
                        fontSize={11}
                        tickLine={false}
                        axisLine={false}
                        domain={[0, 'auto']}
                      />
                      <ZAxis type='number' range={[55, 55]} />
                      <Tooltip
                        cursor={{ strokeDasharray: '3 3' }}
                        content={<ContextLatencyTooltip />}
                      />
                      {latencyP50 > 0 && (
                        <ReferenceLine
                          y={latencyP50}
                          stroke='#10b981'
                          strokeDasharray='4 4'
                          strokeWidth={1.5}
                        />
                      )}
                      {latencyP95 > 0 && (
                        <ReferenceLine
                          y={latencyP95}
                          stroke='#f43f5e'
                          strokeDasharray='4 4'
                          strokeWidth={1.5}
                        />
                      )}
                      {lengthMetricMode !== 'seq' && (
                        <Scatter
                          name='Context len (Token vào)'
                          data={contextLenLatencyData}
                          fill='#38bdf8'
                          fillOpacity={0.85}
                        />
                      )}
                      {lengthMetricMode !== 'context' && (
                        <Scatter
                          name='Seq len (Tổng token)'
                          data={seqLenLatencyData}
                          fill='#a855f7'
                          fillOpacity={0.85}
                        />
                      )}
                    </ScatterChart>
                  </ResponsiveContainer>
                </div>
              )}
            </CardContent>
          </Card>

          {/* Chart B: Binned Avg & P95 Latency by Length Bucket */}
          <Card className='lg:col-span-5 border-border/60 shadow-xs'>
            <CardHeader className='pb-3'>
              <div className='flex items-center gap-2'>
                <BarChart3 className='size-5 text-purple-400' />
                <div>
                  <CardTitle className='text-base font-semibold'>
                    Latency Theo Khoảng Độ Dài
                  </CardTitle>
                  <CardDescription className='text-xs'>
                    So sánh Latency TB và P95 theo từng nhóm{' '}
                    {lengthMetricMode === 'context' ? 'Context len' : 'Seq len'}
                  </CardDescription>
                </div>
              </div>
              <div className='mt-2 flex items-center gap-4 pt-1 text-xs'>
                <span className='inline-flex items-center gap-1.5'>
                  <span className='size-2.5 rounded-xs bg-[#38bdf8]' /> Latency TB (ms)
                </span>
                <span className='inline-flex items-center gap-1.5'>
                  <span className='h-0.5 w-3 bg-[#f43f5e]' /> Latency P95 (ms)
                </span>
              </div>
            </CardHeader>
            <CardContent>
              {lengthBuckets.length === 0 ? (
                <div className='flex h-[300px] w-full items-center justify-center text-xs text-muted-foreground'>
                  Chưa đủ dữ liệu để phân nhóm độ dài.
                </div>
              ) : (
                <div className='h-[300px] w-full'>
                  <ResponsiveContainer width='100%' height='100%'>
                    <ComposedChart
                      data={lengthBuckets}
                      margin={{ top: 15, right: 15, left: -10, bottom: 10 }}
                    >
                      <CartesianGrid strokeDasharray='3 3' stroke='#33333333' vertical={false} />
                      <XAxis
                        dataKey='range'
                        stroke='#888888'
                        fontSize={10}
                        tickLine={false}
                        axisLine={false}
                      />
                      <YAxis
                        stroke='#888888'
                        fontSize={11}
                        tickLine={false}
                        axisLine={false}
                        unit=' ms'
                      />
                      <Tooltip
                        cursor={{ fill: 'rgba(255, 255, 255, 0.05)' }}
                        content={<LengthBucketTooltip />}
                      />
                      <Bar
                        dataKey='avgLatency'
                        name='Latency TB'
                        fill='#38bdf8'
                        radius={[4, 4, 0, 0]}
                        maxBarSize={28}
                      />
                      <Line
                        type='monotone'
                        dataKey='p95Latency'
                        name='Latency P95'
                        stroke='#f43f5e'
                        strokeWidth={2}
                        dot={{ r: 3.5, fill: '#f43f5e' }}
                        activeDot={{ r: 5 }}
                      />
                    </ComposedChart>
                  </ResponsiveContainer>
                </div>
              )}
            </CardContent>
          </Card>
        </div>

        {/* Chart C: Dual-Axis Stacked Seq Len (Context + Output) & Latency per Recent Request */}
        <Card className='border-border/60 shadow-xs mb-6'>
          <CardHeader className='pb-3'>
            <div className='flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between'>
              <div className='flex items-center gap-2'>
                <Activity className='size-5 text-primary' />
                <div>
                  <CardTitle className='text-base font-semibold'>
                    Tương Quan Seq Len (Context + Output) & Latency Theo Request Gần Nhất
                  </CardTitle>
                  <CardDescription className='text-xs'>
                    Cột chồng biểu diễn Context len + Output len (= Seq len) bên trục trái, đường tím biểu diễn Latency (ms) bên trục phải cho {recentRequestTimeline.length} request gần nhất
                  </CardDescription>
                </div>
              </div>
              <div className='flex flex-wrap items-center gap-3 text-xs'>
                <span className='inline-flex items-center gap-1.5'>
                  <span className='size-2.5 rounded-xs bg-[#38bdf8]' /> Context len
                </span>
                <span className='inline-flex items-center gap-1.5'>
                  <span className='size-2.5 rounded-xs bg-[#f97316]' /> Output len
                </span>
                <span className='inline-flex items-center gap-1.5'>
                  <span className='h-0.5 w-3 bg-[#a855f7]' /> Latency (ms)
                </span>
              </div>
            </div>
          </CardHeader>
          <CardContent>
            {recentRequestTimeline.length === 0 ? (
              <div className='flex h-[280px] w-full items-center justify-center text-xs text-muted-foreground'>
                Chưa có lịch sử request AI để hiển thị dòng thời gian.
              </div>
            ) : (
              <div className='h-[300px] w-full'>
                <ResponsiveContainer width='100%' height='100%'>
                  <ComposedChart
                    data={recentRequestTimeline}
                    margin={{ top: 15, right: 15, left: 0, bottom: 5 }}
                  >
                    <CartesianGrid strokeDasharray='3 3' stroke='#33333333' vertical={false} />
                    <XAxis
                      dataKey='label'
                      stroke='#888888'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                    />
                    <YAxis
                      yAxisId='tokens'
                      stroke='#888888'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                      unit=' tok'
                    />
                    <YAxis
                      yAxisId='latency'
                      orientation='right'
                      stroke='#a855f7'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                      unit=' ms'
                    />
                    <Tooltip
                      cursor={{ fill: 'rgba(255, 255, 255, 0.05)' }}
                      content={<RequestTimelineTooltip />}
                    />
                    <Bar
                      yAxisId='tokens'
                      dataKey='promptTokens'
                      stackId='seq'
                      name='Context len'
                      fill='#38bdf8'
                      maxBarSize={22}
                    />
                    <Bar
                      yAxisId='tokens'
                      dataKey='completionTokens'
                      stackId='seq'
                      name='Output len'
                      fill='#f97316'
                      radius={[4, 4, 0, 0]}
                      maxBarSize={22}
                    />
                    <Line
                      yAxisId='latency'
                      type='monotone'
                      dataKey='latencyMs'
                      name='Latency'
                      stroke='#a855f7'
                      strokeWidth={2.5}
                      dot={{ r: 3, fill: '#a855f7' }}
                      activeDot={{ r: 5 }}
                    />
                  </ComposedChart>
                </ResponsiveContainer>
              </div>
            )}
          </CardContent>
        </Card>

        {/* RECHARTS SECTION: Monthly Cost Chart */}
        <Card className='border-border/60 shadow-xs mb-6'>
          <CardHeader className='pb-3'>
            <div className='flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between'>
              <div className='flex items-center gap-2'>
                <Coins className='size-5 text-emerald-500' />
                <div>
                  <CardTitle className='text-base font-semibold'>
                    Biểu Đồ Chi Phí API Gemini 2.5 Flash Hàng Tháng
                  </CardTitle>
                  <CardDescription className='text-xs'>
                    Tính toán chi phí dựa trên đơn giá chính thức của Google: $0.30 trên 1 triệu token vào và $2.50 trên 1 triệu token ra
                  </CardDescription>
                </div>
              </div>
              <div className='flex items-center gap-2'>
                <Badge variant='outline' className='text-xs font-normal border-border/60'>
                  Đơn giá vào: $0.30 / 1M token
                </Badge>
                <Badge variant='outline' className='text-xs font-normal border-border/60'>
                  Đơn giá ra: $2.50 / 1M token
                </Badge>
              </div>
            </div>
          </CardHeader>
          <CardContent>
            <div className='h-[280px] w-full'>
              <ResponsiveContainer width='100%' height='100%'>
                <BarChart
                  data={monthlyCostChart}
                  margin={{ top: 15, right: 15, left: -10, bottom: 0 }}
                >
                  <CartesianGrid strokeDasharray='3 3' stroke='#33333333' vertical={false} />
                  <XAxis
                    dataKey='name'
                    stroke='#888888'
                    fontSize={11}
                    tickLine={false}
                    axisLine={false}
                  />
                  <YAxis
                    stroke='#888888'
                    fontSize={11}
                    tickLine={false}
                    axisLine={false}
                    tickFormatter={(val) => `$${Number(val).toFixed(3)}`}
                  />
                  <Tooltip
                    cursor={{ fill: 'rgba(255, 255, 255, 0.05)' }}
                    contentStyle={{
                      backgroundColor: '#18181b',
                      borderColor: '#27272a',
                      borderRadius: '8px',
                      color: '#f4f4f5',
                      fontSize: '12px',
                      boxShadow: '0 4px 12px rgba(0,0,0,0.5)',
                    }}
                    formatter={(val: any) => [
                      `$${Number(val).toFixed(5)} USD • ${(Math.round(Number(val) * 25400)).toLocaleString()} đ`,
                      'Chi phí ước tính',
                    ]}
                  />
                  <Bar
                    dataKey='costUSD'
                    name='costUSD'
                    fill='#10b981'
                    radius={[4, 4, 0, 0]}
                    maxBarSize={28}
                  />
                </BarChart>
              </ResponsiveContainer>
            </div>
          </CardContent>
        </Card>

        {/* RECHARTS SECTION: AI Star Ratings Chart */}
        <div className='grid gap-6 lg:grid-cols-12 mb-6'>
          {/* Rating Summary & Star Distribution Chart */}
          <Card className='lg:col-span-7 border-border/60 shadow-xs'>
            <CardHeader className='pb-3'>
              <div className='flex items-center justify-between'>
                <div className='flex items-center gap-2'>
                  <Star className='size-5 text-amber-500 fill-amber-500' />
                  <div>
                    <CardTitle className='text-base font-semibold'>
                      Biểu Đồ Phân Bổ Đánh Giá Sao AI
                    </CardTitle>
                    <CardDescription className='text-xs'>
                      Số lượng và tỷ lệ đánh giá từ 1 đến 5 sao của người dùng thực tế
                    </CardDescription>
                  </div>
                </div>
                <Badge variant='outline' className='text-xs font-medium border-amber-500/30 bg-amber-500/10 text-amber-600'>
                  {aiData?.rating?.feedbackCount || 0} lượt đánh giá
                </Badge>
              </div>
            </CardHeader>
            <CardContent>
              <div className='grid sm:grid-cols-12 gap-4 items-center'>
                {/* Left: Big Score Card */}
                <div className='sm:col-span-4 flex flex-col items-center justify-center p-4 rounded-lg bg-muted/40 border border-border/60 text-center'>
                  <div className='text-4xl font-extrabold text-foreground tracking-tight flex items-baseline gap-1'>
                    {aiData?.rating?.avgRating ? aiData.rating.avgRating.toFixed(1) : '5.0'}
                    <span className='text-base font-normal text-muted-foreground'>/ 5.0</span>
                  </div>
                  <div className='flex items-center gap-1 text-amber-500 my-2'>
                    {[1, 2, 3, 4, 5].map((s) => {
                      const avg = aiData?.rating?.avgRating || 5
                      return (
                        <Star
                          key={s}
                          className={`size-4 ${
                            s <= Math.round(avg)
                              ? 'fill-amber-500 text-amber-500'
                              : 'text-muted-foreground/30'
                          }`}
                        />
                      )
                    })}
                  </div>
                  <p className='text-xs text-muted-foreground'>
                    Điểm hài lòng trung bình
                  </p>
                </div>

                {/* Right: Bar Chart of Star Distribution */}
                <div className='sm:col-span-8 h-[220px] w-full'>
                  <ResponsiveContainer width='100%' height='100%'>
                    <BarChart
                      layout='vertical'
                      data={ratingDistribution}
                      margin={{ top: 10, right: 25, left: 10, bottom: 5 }}
                    >
                      <CartesianGrid strokeDasharray='3 3' stroke='#33333322' horizontal={false} />
                      <XAxis type='number' stroke='#888888' fontSize={11} tickLine={false} axisLine={false} allowDecimals={false} />
                      <YAxis
                        type='category'
                        dataKey='label'
                        stroke='#888888'
                        fontSize={11}
                        tickLine={false}
                        axisLine={false}
                        width={50}
                      />
                      <Tooltip
                        cursor={{ fill: 'rgba(255, 255, 255, 0.05)' }}
                        contentStyle={{
                          backgroundColor: '#18181b',
                          borderColor: '#27272a',
                          borderRadius: '8px',
                          color: '#f4f4f5',
                          fontSize: '12px',
                          boxShadow: '0 4px 12px rgba(0,0,0,0.5)',
                        }}
                        formatter={(val: any, _name: any, item: any) => [
                          `${val} lượt đánh giá • ${item.payload.percentage}%`,
                          item.payload.label,
                        ]}
                      />
                      <Bar
                        dataKey='count'
                        name='Số lượt'
                        fill='#f59e0b'
                        radius={[0, 4, 4, 0]}
                        maxBarSize={18}
                      />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              </div>
            </CardContent>
          </Card>

          {/* Rating Trend Chart */}
          <Card className='lg:col-span-5 border-border/60 shadow-xs'>
            <CardHeader className='pb-3'>
              <div className='flex items-center gap-2'>
                <TrendingUp className='size-5 text-amber-500' />
                <div>
                  <CardTitle className='text-base font-semibold'>
                    Xu Hướng Đánh Giá Sao
                  </CardTitle>
                  <CardDescription className='text-xs'>
                    Điểm số đánh giá trung bình theo từng tháng
                  </CardDescription>
                </div>
              </div>
            </CardHeader>
            <CardContent>
              <div className='h-[220px] w-full'>
                <ResponsiveContainer width='100%' height='100%'>
                  <AreaChart
                    data={monthlyRatingChart}
                    margin={{ top: 15, right: 15, left: -20, bottom: 0 }}
                  >
                    <defs>
                      <linearGradient id='ratingGradient' x1='0' y1='0' x2='0' y2='1'>
                        <stop offset='5%' stopColor='#f59e0b' stopOpacity={0.4} />
                        <stop offset='95%' stopColor='#f59e0b' stopOpacity={0.0} />
                      </linearGradient>
                    </defs>
                    <CartesianGrid strokeDasharray='3 3' stroke='#33333333' vertical={false} />
                    <XAxis
                      dataKey='name'
                      stroke='#888888'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                    />
                    <YAxis
                      domain={[0, 5]}
                      ticks={[0, 1, 2, 3, 4, 5]}
                      stroke='#888888'
                      fontSize={11}
                      tickLine={false}
                      axisLine={false}
                    />
                    <Tooltip
                      contentStyle={{
                        backgroundColor: '#18181b',
                        borderColor: '#27272a',
                        borderRadius: '8px',
                        color: '#f4f4f5',
                        fontSize: '12px',
                        boxShadow: '0 4px 12px rgba(0,0,0,0.5)',
                      }}
                      formatter={(val: any) => [`${val} trên 5 sao`, 'Điểm đánh giá trung bình']}
                    />
                    <Area
                      type='monotone'
                      dataKey='avgRating'
                      stroke='#f59e0b'
                      strokeWidth={2}
                      fillOpacity={1}
                      fill='url(#ratingGradient)'
                    />
                  </AreaChart>
                </ResponsiveContainer>
              </div>
            </CardContent>
          </Card>
        </div>

        {/* REAL REQUEST INFERENCE LOGS TABLE WITH FULL PAGINATION */}
        <Card className='border-border/60 shadow-xs mb-6'>
          <CardHeader className='pb-3'>
            <div className='flex items-center justify-between'>
              <div className='flex items-center gap-2'>
                <Layers className='size-5 text-primary' />
                <div>
                  <CardTitle className='text-base font-semibold'>
                    Nhật Ký Truy Vấn AI Thực Tế
                  </CardTitle>
                  <CardDescription className='text-xs'>
                    Tất cả các bản ghi truy vấn Gemini được lưu trong cơ sở dữ liệu
                  </CardDescription>
                </div>
              </div>
              <Badge variant='outline' className='text-xs font-mono'>
                {totalLogs} bản ghi thực tế
              </Badge>
            </div>
          </CardHeader>
          <CardContent className='p-0'>
            <div className='overflow-x-auto'>
              <Table>
                <TableHeader>
                  <TableRow className='text-xs'>
                    <TableHead className='w-[140px] pl-6'>Thời gian</TableHead>
                    <TableHead className='w-[160px]'>Người dùng</TableHead>
                    <TableHead>Nhu cầu ẩm thực</TableHead>
                    <TableHead>Top 3 món gợi ý</TableHead>
                    <TableHead className='text-right w-[140px]'>Token vào / ra</TableHead>
                    <TableHead className='text-right w-[90px]'>Thời gian xử lý</TableHead>
                    <TableHead className='text-center w-[110px]'>Định dạng chuẩn</TableHead>
                    <TableHead className='text-center w-[90px] pr-6'>Đánh giá</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {paginatedLogs.length === 0 ? (
                    <TableRow>
                      <TableCell colSpan={8} className='text-center py-8 text-muted-foreground text-xs'>
                        Chưa có bản ghi gọi AI nào trong cơ sở dữ liệu.
                      </TableCell>
                    </TableRow>
                  ) : (
                    paginatedLogs.map((log) => (
                      <TableRow key={log.id} className='text-xs hover:bg-muted/30'>
                        <TableCell className='font-mono text-[11px] text-muted-foreground whitespace-nowrap pl-6'>
                          {new Date(log.createdAt).toLocaleString('vi-VN', {
                            hour: '2-digit',
                            minute: '2-digit',
                            second: '2-digit',
                            day: '2-digit',
                            month: '2-digit',
                          })}
                        </TableCell>
                        <TableCell>
                          <div className='flex items-center gap-2'>
                            <Avatar className='size-6'>
                              <AvatarImage src={log.user?.avatarUrl || ''} />
                              <AvatarFallback className='text-[10px] bg-primary/10 text-primary'>
                                {(log.user?.username || 'U')[0].toUpperCase()}
                              </AvatarFallback>
                            </Avatar>
                            <span className='font-medium text-foreground truncate max-w-[100px]'>
                              @{log.user?.username || 'khach'}
                            </span>
                          </div>
                        </TableCell>
                        <TableCell className='max-w-[200px] truncate text-foreground font-medium'>
                          {log.craving}
                        </TableCell>
                        <TableCell className='max-w-[320px]'>
                          <div className='space-y-1 py-1'>
                            {log.suggestions && log.suggestions.length > 0 ? (
                              log.suggestions.slice(0, 3).map((dish, i) => (
                                <div key={i} className='flex items-baseline gap-1.5 text-[11px]'>
                                  <span className='font-bold text-primary font-mono text-[10px]'>#{i + 1}</span>
                                  <span className='font-semibold text-foreground'>{dish.dishName}</span>
                                  {dish.estimatedPrice && (
                                    <span className='text-[10px] text-muted-foreground font-mono'>
                                      {dish.estimatedPrice}
                                    </span>
                                  )}
                                </div>
                              ))
                            ) : (
                              <span className='text-muted-foreground text-[11px] italic'>Chưa có gợi ý</span>
                            )}
                          </div>
                        </TableCell>
                        <TableCell className='text-right font-mono text-[11px] whitespace-nowrap'>
                          <span className='text-sky-400'>{log.promptTokens}</span>
                          <span className='text-muted-foreground'> / </span>
                          <span className='text-primary'>{log.completionTokens}</span>
                        </TableCell>
                        <TableCell className='text-right font-mono text-[11px] text-emerald-400 whitespace-nowrap'>
                          {log.latencyMs} ms
                        </TableCell>
                        <TableCell className='text-center'>
                          <Badge
                            variant='outline'
                            className={`text-[10px] py-0 px-2 ${
                              log.isFormatValid
                                ? 'border-emerald-500/30 bg-emerald-500/10 text-emerald-400'
                                : 'border-rose-500/30 bg-rose-500/10 text-rose-400'
                            }`}
                          >
                            {log.isFormatValid ? 'Hợp lệ 100%' : 'Sai format'}
                          </Badge>
                        </TableCell>
                        <TableCell className='text-center font-mono text-[11px] text-amber-400 pr-6'>
                          {log.feedbackRating ? `${log.feedbackRating} ⭐` : '—'}
                        </TableCell>
                      </TableRow>
                    ))
                  )}
                </TableBody>
              </Table>
            </div>

            {/* Pagination Controls */}
            <div className='flex items-center justify-between border-t border-border/50 px-6 py-3 text-xs'>
              <div className='flex items-center gap-2'>
                <span className='text-muted-foreground'>Số dòng mỗi trang:</span>
                <Select
                  value={String(pageSize)}
                  onValueChange={(val) => {
                    setPageSize(Number(val))
                    setCurrentPage(1)
                  }}
                >
                  <SelectTrigger className='h-8 w-16'>
                    <SelectValue placeholder={pageSize} />
                  </SelectTrigger>
                  <SelectContent side='top'>
                    {[5, 10, 20, 50].map((size) => (
                      <SelectItem key={size} value={String(size)}>
                        {size}
                      </SelectItem>
                    ))}
                  </SelectContent>
                </Select>
              </div>

              <div className='flex items-center gap-4'>
                <span className='text-muted-foreground'>
                  Trang {currentPage} trên {totalPages} • Tổng {totalLogs} bản ghi
                </span>
                <div className='flex items-center gap-1'>
                  <Button
                    variant='outline'
                    size='icon'
                    className='size-8'
                    onClick={() => setCurrentPage(1)}
                    disabled={currentPage === 1}
                  >
                    <span className='sr-only'>Trang đầu</span>
                    <DoubleArrowLeftIcon className='size-3.5' />
                  </Button>
                  <Button
                    variant='outline'
                    size='icon'
                    className='size-8'
                    onClick={() => setCurrentPage((p) => Math.max(1, p - 1))}
                    disabled={currentPage === 1}
                  >
                    <span className='sr-only'>Trang trước</span>
                    <ChevronLeftIcon className='size-3.5' />
                  </Button>
                  <Button
                    variant='outline'
                    size='icon'
                    className='size-8'
                    onClick={() => setCurrentPage((p) => Math.min(totalPages, p + 1))}
                    disabled={currentPage === totalPages}
                  >
                    <span className='sr-only'>Trang sau</span>
                    <ChevronRightIcon className='size-3.5' />
                  </Button>
                  <Button
                    variant='outline'
                    size='icon'
                    className='size-8'
                    onClick={() => setCurrentPage(totalPages)}
                    disabled={currentPage === totalPages}
                  >
                    <span className='sr-only'>Trang cuối</span>
                    <DoubleArrowRightIcon className='size-3.5' />
                  </Button>
                </div>
              </div>
            </div>
          </CardContent>
        </Card>
      </Main>
    </>
  )
}
