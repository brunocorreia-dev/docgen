import { useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useWorkspace } from '@/app/providers/AppProviders';
import type { RegisterProjectInput, UpdateProjectInput } from '@/types/domain';

export function useProjects() {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['projects', apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.listProjects(signal),
  });
}

export function useProjectDetail(projectId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['project', projectId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getProject(projectId!, signal),
    enabled: Boolean(projectId),
  });
}

/**
 * Loads the project's declared commands policy (`GET /api/v1/projects/{projectId}/commands`).
 * Read-only in the GUI per docs/api/frontend-integration.md §11 (modifications require CLI token).
 */
export function useProjectCommands(projectId: string | undefined) {
  const { apiClient } = useWorkspace();

  return useQuery({
    queryKey: ['project-commands', projectId, apiClient.mode, apiClient.baseUrl],
    queryFn: ({ signal }) => apiClient.getProjectCommands(projectId!, signal),
    enabled: Boolean(projectId),
    retry: false,
  });
}

export function useRegisterProject() {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (input: RegisterProjectInput) => apiClient.registerProject(input),
    onSuccess: () => {
      // Keep Overview, project selector, and Projects list synchronized without page reload.
      void queryClient.invalidateQueries({ queryKey: ['projects'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
    },
  });
}

export type UpdateProjectMutationVariables =
  | UpdateProjectInput
  | { projectId: string; input: UpdateProjectInput };

export function useUpdateProject(projectId: string) {
  const { apiClient } = useWorkspace();
  const queryClient = useQueryClient();
  const envelopeConnectionRef = useRef(new WeakMap<object, { mode: string; baseUrl: string }>());

  return useMutation({
    mutationFn: async (variables: UpdateProjectMutationVariables) => {
      const capturedClient = apiClient;
      const envelope =
        'projectId' in variables && 'input' in variables
          ? await capturedClient.updateProject(variables.projectId, variables.input)
          : await capturedClient.updateProject(projectId, variables);
      envelopeConnectionRef.current.set(envelope, {
        mode: capturedClient.mode,
        baseUrl: capturedClient.baseUrl,
      });
      return envelope;
    },
    onSuccess: (envelope, variables) => {
      const targetProjectId =
        'projectId' in variables && 'input' in variables ? variables.projectId : projectId;
      const conn = envelopeConnectionRef.current.get(envelope) ?? {
        mode: apiClient.mode,
        baseUrl: apiClient.baseUrl,
      };
      queryClient.setQueryData(['project', targetProjectId, conn.mode, conn.baseUrl], envelope);
      void queryClient.invalidateQueries({
        queryKey: ['project', targetProjectId, conn.mode, conn.baseUrl],
      });
      void queryClient.invalidateQueries({ queryKey: ['projects', conn.mode, conn.baseUrl] });
      void queryClient.invalidateQueries({ queryKey: ['overview', conn.mode, conn.baseUrl] });
    },
  });
}

export function useRemoveProject() {
  const { apiClient, activeProjectId, setActiveProjectId } = useWorkspace();
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (projectId: string) => apiClient.removeProject(projectId),
    onSuccess: (_, removedProjectId) => {
      if (activeProjectId === removedProjectId) {
        setActiveProjectId(null);
      }
      // Cancel in-flight reads and remove only inactive cache entries so a still-mounted
      // ProjectDetailPage does not immediately re-fetch the just-deleted project with 404.
      void queryClient.cancelQueries({ queryKey: ['project', removedProjectId] });
      queryClient.removeQueries({ queryKey: ['project', removedProjectId], type: 'inactive' });
      void queryClient.invalidateQueries({ queryKey: ['projects'] });
      void queryClient.invalidateQueries({ queryKey: ['overview'] });
      void queryClient.invalidateQueries({ queryKey: ['tasks'] });
    },
  });
}
