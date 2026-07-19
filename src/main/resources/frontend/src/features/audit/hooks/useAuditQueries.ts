import { useEffect, useMemo } from 'react';
import { useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query';
import type { UserProfile } from '../../../state/useUserStore';
import { auditApi } from '../api/auditApi';
import type { AuditListFilters } from '../api/auditApiTypes';
import { auditFilterFingerprint } from '../utils/auditFilterQuery';

const auditSubject = (profile: UserProfile | null): string => {
  if (!profile) return 'anonymous';
  const authorizationBoundary = profile.authorizationStamp || 'session';
  return `${profile.id}:${authorizationBoundary}`;
};

export const useAuditQueries = ({
  profile,
  filters,
  eventId,
  snapshotEpoch,
}: {
  profile: UserProfile | null;
  filters: AuditListFilters;
  eventId?: string;
  snapshotEpoch: number;
}) => {
  const queryClient = useQueryClient();
  const subject = auditSubject(profile);
  const filterFingerprint = useMemo(() => auditFilterFingerprint(filters), [filters]);

  useEffect(() => () => {
    queryClient.removeQueries({ queryKey: ['audit', subject] });
  }, [queryClient, subject]);

  const capabilities = useQuery({
    queryKey: ['audit', subject, 'capabilities'],
    queryFn: ({ signal }) => auditApi.capabilities(signal),
    enabled: Boolean(profile),
    staleTime: 0,
    gcTime: 0,
    retry: false,
    placeholderData: undefined,
  });

  const canView = capabilities.data?.uiEnabled === true && capabilities.data.view === true;
  const eventTypes = useQuery({
    queryKey: ['audit', subject, 'event-types'],
    queryFn: ({ signal }) => auditApi.eventTypes(signal),
    enabled: canView,
    staleTime: 0,
    gcTime: 0,
    retry: false,
    placeholderData: undefined,
  });

  const eventsKey = ['audit', subject, 'events', filterFingerprint, snapshotEpoch] as const;
  const events = useInfiniteQuery({
    queryKey: eventsKey,
    queryFn: ({ pageParam, signal }) => auditApi.listEvents(
      filters,
      typeof pageParam === 'string' ? pageParam : undefined,
      capabilities.data?.maxPageSize ? Math.min(50, capabilities.data.maxPageSize) : 50,
      signal,
    ),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage) => lastPage.hasMore && lastPage.nextCursor
      ? lastPage.nextCursor
      : undefined,
    enabled: canView,
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
    placeholderData: undefined,
  });

  const detail = useQuery({
    queryKey: ['audit', subject, 'detail', eventId],
    queryFn: ({ signal }) => auditApi.eventDetail(eventId as string, signal),
    enabled: canView && Boolean(eventId),
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
    placeholderData: undefined,
  });

  const related = useQuery({
    queryKey: ['audit', subject, 'related', eventId],
    queryFn: ({ signal }) => auditApi.relatedEvents(eventId as string, signal),
    enabled: canView && Boolean(eventId),
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
    placeholderData: undefined,
  });

  const snapshotAt = events.data?.pages?.[0]?.snapshotAt;
  const newEvents = useQuery({
    queryKey: ['audit', subject, 'new-events', filterFingerprint, snapshotAt],
    queryFn: ({ signal }) => auditApi.newEvents(filters, snapshotAt as string, signal),
    enabled: canView && Boolean(snapshotAt),
    staleTime: 0,
    gcTime: 0,
    retry: false,
    refetchInterval: 30_000,
    refetchIntervalInBackground: false,
    placeholderData: undefined,
  });

  return { capabilities, eventTypes, events, detail, related, newEvents, eventsKey };
};
