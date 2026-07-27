/**
 * Zustand store для управления состоянием модуля Issues
 */

import { create } from 'zustand';
import { devtools } from 'zustand/middleware';
import {
  CreateIssueRequest,
  IssueResponse,
  IssueSearchRequest,
  IssueAnalyticsDto,
  AssigneeType,
  IssueCommentDto,
  IssueLinkDto,
  IssueStatus,
  UpdateIssueRequest
} from '../types';
import * as issuesApi from '../api/issuesApi';
import { issueErrorMessage } from '../issueErrorMessage';

interface IssuesState {
  // Состояние
  issues: IssueResponse[];
  currentIssue: IssueResponse | null;
  comments: IssueCommentDto[];
  links: IssueLinkDto[];
  analytics: IssueAnalyticsDto | null;
  loading: boolean;
  error: string | null;
  totalElements: number;
  totalPages: number;
  searchFilters: Partial<IssueSearchRequest>;

  // Действия
  fetchIssueById: (id: string) => Promise<void>;
  fetchIssuesByProject: (projectId: string) => Promise<void>;
  fetchIssuesByAssignee: (assigneeId: string) => Promise<void>;
  searchIssues: (request: Partial<IssueSearchRequest>) => Promise<void>;
  createIssue: (request: CreateIssueRequest) => Promise<IssueResponse>;
  updateIssue: (id: string, request: UpdateIssueRequest) => Promise<IssueResponse>;
  deleteIssue: (id: string) => Promise<void>;
  cloneIssue: (id: string) => Promise<IssueResponse>;
  bulkDeleteIssues: (ids: string[]) => Promise<void>;
  bulkCloneIssues: (ids: string[]) => Promise<void>;
  bulkUpdateStatus: (ids: string[], status: IssueStatus) => Promise<void>;
  bulkUpdateAssignee: (ids: string[], assigneeId: string | null) => Promise<void>;
  fetchAnalytics: () => Promise<void>;
  fetchComments: (issueId: string) => Promise<void>;
  addComment: (issueId: string, content: string) => Promise<void>;
  fetchLinks: (issueId: string) => Promise<void>;
  addLink: (sourceId: string, targetId: string, type: string) => Promise<void>;
  setCurrentIssue: (issue: IssueResponse | null) => void;
  setSearchFilters: (filters: Partial<IssueSearchRequest>) => void;
  clearError: () => void;
}

const withDefaults = (request: Partial<IssueSearchRequest>): IssueSearchRequest => ({
  page: request.page ?? 0,
  size: request.size ?? 20,
  sort: request.sort ?? 'updatedAt',
  sortDir: request.sortDir ?? 'DESC',
  ...request
});

export const useIssuesStore = create<IssuesState>()(
  devtools(
    (set, get) => ({
      issues: [],
      currentIssue: null,
      comments: [],
      links: [],
      analytics: null,
      loading: false,
      error: null,
      totalElements: 0,
      totalPages: 0,
      searchFilters: {
        page: 0,
        size: 20,
        sort: 'updatedAt',
        sortDir: 'DESC'
      },

      fetchIssueById: async (id: string) => {
        set({ loading: true, error: null });
        try {
          const issue = await issuesApi.getIssueById(id);
          set({ currentIssue: issue, loading: false });
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      fetchIssuesByProject: async (projectId: string) => {
        set({ loading: true, error: null });
        try {
          const issues = await issuesApi.getIssuesByProject(projectId);
          set({ issues, loading: false });
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      fetchIssuesByAssignee: async (assigneeId: string) => {
        set({ loading: true, error: null });
        try {
          const issues = await issuesApi.getIssuesByAssignee(assigneeId);
          set({ issues, loading: false });
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      searchIssues: async (request: Partial<IssueSearchRequest>) => {
        set({ loading: true, error: null });
        try {
          const normalizedRequest = withDefaults(request);
          const result = await issuesApi.searchIssues(normalizedRequest);
          set({
            issues: result.content,
            totalElements: result.totalElements,
            totalPages: result.totalPages,
            loading: false
          });
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      createIssue: async (request) => {
        set({ loading: true, error: null });
        try {
          const issue = await issuesApi.createIssue(request);
          set(state => ({
            issues: [...state.issues, issue],
            loading: false
          }));
          return issue;
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
          throw err;
        }
      },

      updateIssue: async (id, request) => {
        set({ loading: true, error: null });
        try {
          const updatedIssue = await issuesApi.updateIssue(id, request);
          set(state => ({
            issues: state.issues.map(i => i.id === id ? updatedIssue : i),
            currentIssue: state.currentIssue?.id === id ? updatedIssue : state.currentIssue,
            loading: false
          }));
          return updatedIssue;
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
          throw err;
        }
      },

      deleteIssue: async (id) => {
        set({ loading: true, error: null });
        try {
          await issuesApi.deleteIssue(id);
          set(state => ({
            issues: state.issues.filter(i => i.id !== id),
            currentIssue: state.currentIssue?.id === id ? null : state.currentIssue,
            loading: false
          }));
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      cloneIssue: async (id: string) => {
        set({ loading: true, error: null });
        try {
          const newIssue = await issuesApi.cloneIssue(id);
          const state = get();
          if (state.searchFilters.projectId) {
            const result = await issuesApi.searchIssues(withDefaults({
              ...state.searchFilters,
              page: 0
            }));
            set({
              issues: result.content,
              totalElements: result.totalElements,
              totalPages: result.totalPages,
              loading: false
            });
          } else {
            set({
              issues: [newIssue, ...state.issues],
              totalElements: state.totalElements + 1,
              loading: false
            });
          }

          return newIssue;
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
          throw err;
        }
      },

      bulkDeleteIssues: async (ids: string[]) => {
        set({ loading: true, error: null });
        try {
          await issuesApi.bulkDeleteIssues(ids);
          set(state => ({
            issues: state.issues.filter(i => !ids.includes(i.id)),
            loading: false
          }));
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      bulkUpdateStatus: async (ids: string[], status: IssueStatus) => {
        set({ loading: true, error: null });
        try {
          await issuesApi.bulkUpdateStatus(ids, status);
          set(state => ({
            issues: state.issues.map(i => ids.includes(i.id) ? { ...i, status } : i),
            loading: false
          }));
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
          throw err;
        }
      },

      bulkUpdateAssignee: async (ids: string[], assigneeId: string | null) => {
        set({ loading: true, error: null });
        try {
          await issuesApi.bulkUpdateAssignee(ids, assigneeId);
          set(state => ({
            issues: state.issues.map(i => ids.includes(i.id) ? {
              ...i,
              assigneeId,
              assigneeType: assigneeId ? AssigneeType.HUMAN : AssigneeType.UNASSIGNED,
              assigneeName: null,
              assignee: undefined,
            } : i),
            loading: false
          }));
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
          throw err;
        }
      },

      bulkCloneIssues: async (ids: string[]) => {
        set({ loading: true, error: null });
        try {
          const state = get();
          await issuesApi.bulkCloneIssues(ids);
          const result = await issuesApi.searchIssues(withDefaults({
            ...state.searchFilters,
            page: 0
          }));
            set({
              issues: result.content,
              totalElements: result.totalElements,
              totalPages: result.totalPages,
              loading: false
            });
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      fetchAnalytics: async () => {
        set({ loading: true, error: null });
        try {
          const analytics = await issuesApi.getIssueAnalytics();
          set({ analytics, loading: false });
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      fetchComments: async (issueId) => {
        set({ loading: true, error: null });
        try {
          const comments = await issuesApi.getIssueComments(issueId);
          set({ comments, loading: false });
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      addComment: async (issueId, content) => {
        set({ loading: true, error: null });
        try {
          const comment = await issuesApi.createIssueComment(issueId, content);
          set(state => ({
            comments: [...state.comments, comment],
            loading: false
          }));
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      fetchLinks: async (issueId) => {
        set({ loading: true, error: null });
        try {
          const links = await issuesApi.getIssueLinks(issueId);
          set({ links, loading: false });
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      addLink: async (sourceId, targetId, type) => {
        set({ loading: true, error: null });
        try {
          const link = await issuesApi.createIssueLink(sourceId, targetId, type);
          set(state => ({
            links: [...state.links, link],
            loading: false
          }));
        } catch (err) {
          set({ error: issueErrorMessage(err), loading: false });
        }
      },

      setCurrentIssue: (issue) => set({ currentIssue: issue }),

      setSearchFilters: (filters) => set(state => {
        const nextFilters: Partial<IssueSearchRequest> = { ...state.searchFilters };

        (Object.keys(filters) as Array<keyof IssueSearchRequest>).forEach((key) => {
          const value = filters[key];
          if (value === undefined || value === null || value === '' || (Array.isArray(value) && value.length === 0)) {
            delete nextFilters[key];
            return;
          }
          Object.assign(nextFilters, { [key]: value });
        });

        return {
          searchFilters: {
            page: nextFilters.page ?? 0,
            size: nextFilters.size ?? 20,
            sort: nextFilters.sort ?? 'updatedAt',
            sortDir: nextFilters.sortDir ?? 'DESC',
            ...nextFilters
          }
        };
      }),

      clearError: () => set({ error: null })
    }),
    { name: 'issues-store' }
  )
);
