import React, { useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { Ban, CalendarClock, Check, ChevronLeft, ChevronRight, Gauge, Info, SkipForward, XCircle } from 'lucide-react';
import api from '../../api/axiosClient';
import { errorMessage } from '../../api/errors';
import { queryClient, useNotices, useSchedules } from '../../api/queries';
import { formatTime } from '../../lib/format';
import { duration, ease, stagger, useMotionAllowed } from '../../design/motion';
import { useNow } from '../../hooks/useNow';
import EmptyState from '../ui/EmptyState';
import Skeleton from '../ui/Skeleton';

const PAGE_SIZE = 20;
const DAY_MS = 24 * 60 * 60 * 1000;

// Quieter than a security alert: these are things to know, not things to fear
const KINDS = {
  UPCOMING_RUN: { label: 'Payment coming up', icon: CalendarClock, edge: 'before:bg-gold', tint: 'text-gold' },
  RUN_SKIPPED: { label: 'Payment skipped', icon: SkipForward, edge: 'before:bg-ivory-3', tint: 'text-ivory-2' },
  RUN_FAILED: { label: 'Payment not made', icon: XCircle, edge: 'before:bg-ochre', tint: 'text-ochre' },
  SCHEDULE_OFF: { label: 'Schedule switched off', icon: Ban, edge: 'before:bg-garnet', tint: 'text-garnet' },
  LIMIT_CHANGED: { label: 'Limit change', icon: Gauge, edge: 'before:bg-ochre', tint: 'text-ochre' },
};
const OTHER = { icon: Info, edge: 'before:bg-ivory-3', tint: 'text-ivory-2' };

/** The notices of the signed-in person, with a way to skip the payment one of them announces. */
const NoticeList = () => {
  const allowed = useMotionAllowed();
  const now = useNow();
  const [page, setPage] = useState(0);
  const [problem, setProblem] = useState('');
  const query = useNotices({ page, size: PAGE_SIZE });
  const schedules = useSchedules().data ?? [];
  const notices = query.data?.notices ?? [];

  const refresh = () => Promise.all(['notices', 'schedules'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })));

  const act = async (send) => {
    setProblem('');
    try {
      await send();
      await refresh();
    } catch (error) {
      setProblem(errorMessage(error));
    }
  };

  // Only while the run it announced is the next one, and not yet skipped
  const canSkip = (notice) => {
    if (notice.kind !== 'UPCOMING_RUN' || notice.scheduleId == null) return false;
    const schedule = schedules.find((item) => item.id === notice.scheduleId);
    if (!schedule?.active || schedule.skipNext || !schedule.nextExecutionTime) return false;
    const away = new Date(schedule.nextExecutionTime).getTime() - now;
    return away > 0 && away <= DAY_MS + 60_000;
  };

  const skip = (notice) => act(async () => {
    await api.post(`/api/schedules/${notice.scheduleId}/skip-next`);
    await api.post(`/api/notices/${notice.id}/read`);
  });

  const ordered = [...notices.filter((notice) => !notice.readAt), ...notices.filter((notice) => notice.readAt)];

  return (
    <div className="space-y-4">
      {(problem || query.error) && <p role="alert" className="note note-error">{problem || errorMessage(query.error)}</p>}
      {query.isPending && <div className="space-y-3"><Skeleton className="h-24" /><Skeleton className="h-24" /></div>}

      <ul className="space-y-3">
        <AnimatePresence initial={false}>
          {ordered.map((notice, index) => {
            const kind = KINDS[notice.kind] ?? { ...OTHER, label: notice.kind };
            const { label, icon: Icon } = kind;
            const read = Boolean(notice.readAt);
            return (
              <motion.li
                key={notice.id}
                layout={allowed ? 'position' : false}
                initial={allowed ? { opacity: 0, y: 12 } : false}
                animate={{ opacity: 1, y: 0, transition: { delay: stagger(index), duration: duration.base, ease: ease.out } }}
                className={`relative flex flex-col gap-4 overflow-hidden rounded-card border p-5 pl-6 shadow-e2 before:absolute before:inset-y-0 before:left-0 before:w-1 sm:flex-row sm:items-center ${kind.edge} ${read ? 'border-line bg-noir-1/70 before:opacity-40' : 'border-line-strong bg-noir-2'}`}
              >
                <span aria-hidden="true" className={`grid h-11 w-11 shrink-0 place-items-center rounded-full border border-line bg-white/[0.03] ${read ? 'text-ivory-3' : kind.tint}`}>
                  <Icon size={20} strokeWidth={1.75} />
                </span>
                <div className="min-w-0 flex-1">
                  <p className={`font-medium ${read ? 'text-ivory-2' : 'text-ivory'}`}>{label}</p>
                  <p className="break-words text-sm text-ivory-2">{notice.detail}</p>
                  <p className="numerals mt-1 text-xs text-ivory-3">{formatTime(notice.createdAt)}</p>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  {canSkip(notice) && (
                    <button type="button" onClick={() => skip(notice)} className="btn btn-glass btn-sm"><SkipForward size={16} aria-hidden="true" /> Skip this time</button>
                  )}
                  {read
                    ? <span className="flex items-center gap-1 text-xs font-medium text-ivory-3"><Check size={14} aria-hidden="true" /> Read</span>
                    : <button type="button" onClick={() => act(() => api.post(`/api/notices/${notice.id}/read`))} className="btn btn-glass btn-sm"><Check size={16} aria-hidden="true" /> Mark as read</button>}
                </div>
              </motion.li>
            );
          })}
        </AnimatePresence>
      </ul>

      {query.data && notices.length === 0 && (
        <EmptyState icon={CalendarClock} title="No notices.">A day before a scheduled payment runs, and whenever one does not, it is noted here.</EmptyState>
      )}

      {(page > 0 || notices.length === PAGE_SIZE) && (
        <div className="flex items-center justify-center gap-3">
          <button type="button" aria-label="Previous page" disabled={page === 0} onClick={() => setPage(page - 1)} className="btn btn-glass btn-icon btn-sm"><ChevronLeft size={16} aria-hidden="true" /></button>
          <span className="text-sm text-ivory-3">Page {page + 1}</span>
          <button type="button" aria-label="Next page" disabled={notices.length < PAGE_SIZE} onClick={() => setPage(page + 1)} className="btn btn-glass btn-icon btn-sm"><ChevronRight size={16} aria-hidden="true" /></button>
        </div>
      )}
    </div>
  );
};

export default NoticeList;
