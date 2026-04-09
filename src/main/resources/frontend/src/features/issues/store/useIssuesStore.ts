/**
 * Zustand store для управления состоянием модуля Issues
 */

import { create } from 'zustand';
import { devtools } from 'zustand/middleware';
import {
  IssueResponse,
  IssueSearchRequest,
  IssueAnalyticsDto,
  IssueCommentDto,
  IssueLinkDto
} from '../types';
import * as issuesApi from '../api/issuesApi';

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
  searchIssues: (request: IssueSearchRequest) => Promise<void>;
  createIssue: (request: any) => Promise<IssueResponse>;
  updateIssue: (id: string, request: any) => Promise<IssueResponse>;
  deleteIssue: (id: string) => Promise<void>;
  fetchAnalytics: () => Promise<void>;
  fetchComments: (issueId: string) => Promise<void>;
  addComment: (issueId: string, content: string) => Promise<void>;
  fetchLinks: (issueId: string) => Promise<void>;
  addLink: (sourceId: string, targetId: string, type: string) => Promise<void>;
  setCurrentIssue: (issue: IssueResponse | null) => void;
  setSearchFilters: (filters: Partial<IssueSearchRequest>) => void;
  clearError: () => void;
}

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
        sort: 'createdAt',
        direction: 'DESC'
      },

      fetchIssueById: async (id: string) => {
        set({ loading: true, error: null });
        try {
          const issue = await issuesApi.getIssueById(id);
          set({ currentIssue: issue, loading: false });
        } catch (err: any) {
          set({ error: err.message, loading: false });
        }
      },

      fetchIssuesByProject: async (projectId: string) => {
        set({ loading: true, error: null });
        try {
          const issues = await issuesApi.getIssuesByProject(projectId);
          set({ issues, loading: false });
        } catch (err: any) {
          set({ error: err.message, loading: false });
        }
      },

      fetchIssuesByAssignee: async (assigneeId: string) => {
        set({ loading: true, error: null });
        try {
          const issues = await issuesApi.getIssuesByAssignee(assigneeId);
          set({ issues, loading: false });
        } catch (err: any) {
          set({ error: err.message, loading: false });
        }
      },

      searchIssues: async (request: IssueSearchRequest) => {
        set({ loading: true, error: null });
        try {
          const result = await issuesApi.searchIssues(request);
          set({
            issues: result.content,
            totalElements: result.totalElements,
            totalPages: result.totalPages,
            loading: false
          });
        } catch (err: any) {
          set({ error: err.message, loading: false });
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
        } catch (err: any) {
          set({ error: err.message, loading: false });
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
        } catch (err: any) {
          set({ error: err.message, loading: false });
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
        } catch (err: any) {
          set({ error: err.message, loading: false });
        }
      },

      fetchAnalytics: async () => {
        set({ loading: true, error: null });
        try {
          const analytics = await issuesApi.getIssueAnalytics();
          set({ analytics, loading: false });
        } catch (err: any) {
          set({ error: err.message, loading: false });
        }
      },

      fetchComments: async (issueId) => {
        set({ loading: true, error: null });
        try {
          const comments = await issuesApi.getIssueComments(issueId);
          set({ comments, loading: false });
        } catch (err: any) {
          set({ error: err.message, loading: false });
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
        } catch (err: any) {
          set({ error: err.message, loading: false });
        }
      },

      fetchLinks: async (issueId) => {
        set({ loading: true, error: null });
        try {
          const links = await issuesApi.getIssueLinks(issueId);
          set({ links, loading: false });
        } catch (err: any) {
          set({ error: err.message, loading: false });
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
        } catch (err: any) {
          set({ error: err.message, loading: false });
        }
      },

      setCurrentIssue: (issue) => set({ currentIssue: issue }),

      setSearchFilters: (filters) => set(state => ({
        searchFilters: { ...state.searchFilters, ...filters }
      })),

      clearError: () => set({ error: null })
    }),
    { name: 'issues-store' }
  )
);
