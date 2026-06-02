import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import * as requirementsApi from '../api/requirementsApi';

// Query keys
export const requirementsKeys = {
    all: ['requirements'] as const,
    lists: () => [...requirementsKeys.all, 'list'] as const,
    list: (projectId: string) => [...requirementsKeys.lists(), projectId] as const,
    details: () => [...requirementsKeys.all, 'detail'] as const,
    detail: (id: string) => [...requirementsKeys.details(), id] as const,
    links: (requirementId: string) => [...requirementsKeys.all, 'links', requirementId] as const,
    matrix: (projectId: string) => [...requirementsKeys.all, 'matrix', projectId] as const,
    stats: (projectId: string) => [...requirementsKeys.all, 'stats', projectId] as const,
};

// Hook for fetching project requirements
export function useProjectRequirements(projectId: string) {
    return useQuery({
        queryKey: requirementsKeys.list(projectId),
        queryFn: () => requirementsApi.getProjectRequirements(projectId),
        enabled: !!projectId,
    });
}

// Hook for fetching single requirement
export function useRequirement(requirementId: string) {
    return useQuery({
        queryKey: requirementsKeys.detail(requirementId),
        queryFn: () => requirementsApi.getRequirement(requirementId),
        enabled: !!requirementId,
    });
}

// Hook for fetching requirement links
export function useRequirementLinks(requirementId: string) {
    return useQuery({
        queryKey: requirementsKeys.links(requirementId),
        queryFn: () => requirementsApi.getRequirementLinks(requirementId),
        enabled: !!requirementId,
    });
}

// Hook for fetching traceability matrix
export function useTraceabilityMatrix(projectId: string) {
    return useQuery({
        queryKey: requirementsKeys.matrix(projectId),
        queryFn: () => requirementsApi.getTraceabilityMatrix(projectId),
        enabled: !!projectId,
    });
}

// Hook for fetching coverage stats
export function useCoverageStats(projectId: string) {
    return useQuery({
        queryKey: requirementsKeys.stats(projectId),
        queryFn: () => requirementsApi.getCoverageStats(projectId),
        enabled: !!projectId,
    });
}

// Hook for creating requirement
export function useCreateRequirement(projectId: string) {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: (data: requirementsApi.CreateRequirementRequest) =>
            requirementsApi.createRequirement({ ...data, projectId }),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.list(projectId) });
            queryClient.invalidateQueries({ queryKey: requirementsKeys.matrix(projectId) });
            queryClient.invalidateQueries({ queryKey: requirementsKeys.stats(projectId) });
        },
    });
}

// Hook for updating requirement
export function useUpdateRequirement() {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: ({ id, data }: { id: string; data: Partial<requirementsApi.CreateRequirementRequest> }) =>
            requirementsApi.updateRequirement(id, data),
        onSuccess: (_, variables) => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.detail(variables.id) });
            queryClient.invalidateQueries({ queryKey: requirementsKeys.all });
        },
    });
}

// Hook for approving requirement
export function useApproveRequirement() {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: (id: string) => requirementsApi.approveRequirement(id),
        onSuccess: (_, id) => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.detail(id) });
            queryClient.invalidateQueries({ queryKey: requirementsKeys.all });
        },
    });
}

// Hook for rejecting requirement
export function useRejectRequirement() {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: (id: string) => requirementsApi.rejectRequirement(id),
        onSuccess: (_, id) => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.detail(id) });
            queryClient.invalidateQueries({ queryKey: requirementsKeys.all });
        },
    });
}

// Hook for creating link
export function useCreateLink() {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: (data: requirementsApi.CreateLinkRequest) =>
            requirementsApi.createLink(data),
        onSuccess: (_, variables) => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.links(variables.requirementId) });
            queryClient.invalidateQueries({ queryKey: requirementsKeys.all });
        },
    });
}

// Hook for deleting link
export function useDeleteLink(requirementId: string) {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: (linkId: string) => requirementsApi.deleteLink(linkId),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.links(requirementId) });
            queryClient.invalidateQueries({ queryKey: requirementsKeys.all });
        },
    });
}

// Hook for extracting requirements from document
export function useExtractRequirements() {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: (data: requirementsApi.ExtractRequirementsRequest) =>
            requirementsApi.extractRequirements(data),
        onSuccess: (_, variables) => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.list(variables.projectId) });
        },
    });
}

// Hook for matching requirements with test cases
export function useMatchRequirements() {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: (data: requirementsApi.MatchRequirementsRequest) =>
            requirementsApi.matchRequirements(data),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.all });
        },
    });
}

// Hook for extracting and matching in one operation
export function useExtractAndMatch() {
    const queryClient = useQueryClient();
    
    return useMutation({
        mutationFn: (data: requirementsApi.ExtractRequirementsRequest) =>
            requirementsApi.extractAndMatch(data),
        onSuccess: (_, variables) => {
            queryClient.invalidateQueries({ queryKey: requirementsKeys.list(variables.projectId) });
            queryClient.invalidateQueries({ queryKey: requirementsKeys.all });
        },
    });
}
