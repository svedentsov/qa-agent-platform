import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import * as knowledgeApi from '../api/knowledgeApi';
import { KnowledgePage, FileDto, KnowledgePageTreeNode, Page } from '../../../types';
import { UnifiedItem } from '../types';
import { naturalCompare } from '../utils';

const TREE_FILE_PAGE_SIZE = 250;

export function useKnowledgeTree(selectedSpaceId: string | null = null) {
    const treeQueryKey = ['knowledge-page-tree', selectedSpaceId ?? null];
    const {
        data: treeNodes = [],
        isLoading: isLoadingTree,
        error: treeError,
    } = useQuery<KnowledgePageTreeNode[]>({
        queryKey: treeQueryKey,
        queryFn: () => knowledgeApi.getKnowledgePageTree(selectedSpaceId),
        refetchInterval: (query) => query.state.data?.some(hasIndexingNode) ? 3000 : false,
    });

    const { data: knowledgePages = [], isLoading: isLoadingPages } = useQuery<KnowledgePage[]>({
        queryKey: ['knowledge-pages'],
        queryFn: knowledgeApi.getKnowledgePages,
        refetchInterval: (query) => query.state.data?.some(p => p.status === 'INDEXING') ? 3000 : false
    });

    const { data: filesPage, isLoading: isLoadingFiles } = useQuery<Page<FileDto>>({
        queryKey: ['files', 'tree'],
        queryFn: () => knowledgeApi.getFiles({
            page: 0,
            size: TREE_FILE_PAGE_SIZE,
            sort: 'createdAt',
            direction: 'DESC',
            query: '',
        }),
    });

    const unifiedItems = useMemo((): UnifiedItem[] => {
        const filePageStatusByFileId = new Map<string, UnifiedItem['status']>();
        const pages: UnifiedItem[] = knowledgePages.map(page => ({
            id: page.id!,
            type: 'page',
            title: page.title,
            content: page.content,
            size: page.content?.length || 0,
            status: page.status || 'PENDING',
            errorMessage: page.errorMessage,
            createdAt: page.createdAt,
            updatedAt: page.updatedAt,
            sourceFileId: page.sourceFileId,
            sourcePageId: page.sourcePageId,
            sourceFragmentType: page.sourceFragmentType,
            testModelSource: page.testModelSource,
            requirementType: page.requirementType,
            requirementPriority: page.requirementPriority,
            classificationConfidence: page.classificationConfidence,
            spaceId: page.spaceId,
            originalItem: page,
        }));
        knowledgePages.forEach(page => {
            if (!page.sourceFileId) {
                return;
            }
            if (page.sourceFragmentType && page.sourceFragmentType !== 'FULL_FILE') {
                return;
            }
            filePageStatusByFileId.set(page.sourceFileId, page.status || 'PENDING');
        });

        const files: UnifiedItem[] = (filesPage?.content || []).map(file => ({
            id: file.id,
            type: 'file',
            title: file.fileName,
            size: file.fileSize,
            createdAt: file.createdAt,
            updatedAt: file.updatedAt,
            mimeType: file.mimeType,
            fileName: file.fileName,
            status: filePageStatusByFileId.get(file.id) ?? 'PENDING',
            spaceId: file.spaceId,
            originalItem: file,
        }));

        return [...pages, ...files];
    }, [knowledgePages, filesPage]);

    const itemsByTreeKey = useMemo(() => {
        return new Map(unifiedItems.map(item => [`${item.type.toUpperCase()}:${item.id}`, item]));
    }, [unifiedItems]);

    const treeItems = useMemo(() => {
        const flatten = (nodes: KnowledgePageTreeNode[], depth: number): UnifiedItem[] => {
            return nodes.flatMap(node => {
                const itemType = node.itemType.toLowerCase() as UnifiedItem['type'];
                const sourceItem = node.itemId ? itemsByTreeKey.get(`${node.itemType}:${node.itemId}`) : undefined;
                const baseItem: UnifiedItem = sourceItem
                    ? {
                        ...sourceItem,
                        title: node.title || sourceItem.title,
                        status: itemType === 'file' ? sourceItem.status : (node.status || sourceItem.status),
                        errorMessage: node.errorMessage || sourceItem.errorMessage,
                        size: node.size ?? sourceItem.size,
                        sourceFileId: node.sourceFileId ?? sourceItem.sourceFileId,
                        sourcePageId: node.sourcePageId ?? sourceItem.sourcePageId,
                        sourceFragmentType: node.sourceFragmentType ?? sourceItem.sourceFragmentType,
                        testModelSource: node.testModelSource ?? sourceItem.testModelSource,
                        requirementType: node.requirementType ?? sourceItem.requirementType,
                        requirementPriority: node.requirementPriority ?? sourceItem.requirementPriority,
                        classificationConfidence: node.classificationConfidence ?? sourceItem.classificationConfidence,
                    }
                    : {
                        id: node.itemId || node.id,
                        type: itemType,
                        title: node.title,
                        size: node.size || 0,
                        status: node.status,
                        errorMessage: node.errorMessage,
                        createdAt: node.createdAt,
                        updatedAt: node.updatedAt,
                        sourceFileId: node.sourceFileId,
                        sourcePageId: node.sourcePageId,
                        sourceFragmentType: node.sourceFragmentType,
                        testModelSource: node.testModelSource,
                        requirementType: node.requirementType,
                        requirementPriority: node.requirementPriority,
                        classificationConfidence: node.classificationConfidence,
                        spaceId: node.spaceId,
                        originalItem: node,
                    };

                const currentItem: UnifiedItem = {
                    ...baseItem,
                    treeNodeId: node.id,
                    parentTreeNodeId: node.parentId,
                    treeDepth: depth,
                    sortOrder: node.sortOrder,
                    spaceId: node.spaceId || baseItem.spaceId,
                    originalItem: sourceItem?.originalItem || node,
                };

                return [
                    currentItem,
                    ...flatten(node.children || [], depth + 1),
                ];
            });
        };

        return flatten(treeNodes, 0);
    }, [itemsByTreeKey, treeNodes]);

    const items = useMemo(() => {
        if (!treeError && treeNodes.length > 0) {
            return treeItems;
        }

        let scopedItems = unifiedItems;
        if (selectedSpaceId) {
            scopedItems = scopedItems.filter(item => item.spaceId === selectedSpaceId);
        }

        return [...scopedItems].sort((a, b) => {
            if (a.type !== b.type) {
                return a.type === 'page' ? -1 : 1;
            }
            return naturalCompare(a.title, b.title);
        });
    }, [treeError, treeItems, treeNodes.length, unifiedItems, selectedSpaceId]);

    return {
        items,
        isLoading: isLoadingTree || isLoadingPages || isLoadingFiles,
    };
}

function hasIndexingNode(node: KnowledgePageTreeNode): boolean {
    return node.status === 'INDEXING' || (node.children || []).some(hasIndexingNode);
}
