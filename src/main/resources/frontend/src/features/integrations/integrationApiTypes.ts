export interface IntegrationDto {
    id?: string;
    name: string;
    type: string;
    baseUrl: string;
    description: string;
    authMethod: string;
    username: string;
    token: string;
    syncFrequency: string;
    maxArtifacts: number;
    syncStartDate: string;
    customParams: string;
    accessRoles: string;
    preserveToken: boolean;
    isActive?: boolean;
}
