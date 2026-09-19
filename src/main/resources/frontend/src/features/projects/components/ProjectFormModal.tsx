import {useEffect, useRef, useState} from 'react';
import {Button, FormGroup, Input, ModalOverlay, Textarea} from '../../../components';
import {confirmAction} from '../../../components/confirmation/confirmAction';
import type {
  Project,
  ProjectCreateRequest,
  ProjectFormData,
  ProjectPatchRequest,
} from '../projectTypes';
import type {ProjectApiErrorInfo} from '../projectApi';
import styles from './ProjectFormModal.module.css';

const EMPTY_FORM: ProjectFormData = {
  name: '',
  description: '',
  confluenceUrl: '',
  jiraProjectKey: '',
};

const MAX_DESCRIPTION_LENGTH = 10_000;

export type ProjectFormField = keyof ProjectFormData;
export type ProjectFormErrors = Partial<Record<ProjectFormField, string>>;

const normalizeOptional = (value: string): string => value.trim();

export const validateProjectForm = (form: ProjectFormData): ProjectFormErrors => {
  const errors: ProjectFormErrors = {};
  const name = form.name.trim();
  const confluenceUrl = normalizeOptional(form.confluenceUrl);

  if (!name) errors.name = 'Введите название проекта';
  else if (name.length > 255) errors.name = 'Название не должно превышать 255 символов';
  if (form.description.length > MAX_DESCRIPTION_LENGTH) errors.description = 'Описание не должно превышать 10000 символов';
  if (form.jiraProjectKey.length > 50) errors.jiraProjectKey = 'Ключ Jira не должен превышать 50 символов';
  if (confluenceUrl) {
    try {
      const parsed = new URL(confluenceUrl);
      if (!['http:', 'https:'].includes(parsed.protocol)) throw new Error('unsupported protocol');
    } catch {
      errors.confluenceUrl = 'Укажите корректный URL с протоколом http или https';
    }
  }

  return errors;
};

export const toCreateProjectRequest = (form: ProjectFormData): ProjectCreateRequest => ({
  name: form.name.trim(),
  description: normalizeOptional(form.description) || null,
  confluenceUrl: normalizeOptional(form.confluenceUrl) || null,
  jiraProjectKey: normalizeOptional(form.jiraProjectKey) || null,
});

export const projectToFormData = (project: Project | null | undefined): ProjectFormData => project ? ({
  name: project.name,
  description: project.description ?? '',
  confluenceUrl: project.confluenceUrl ?? '',
  jiraProjectKey: project.jiraProjectKey ?? '',
}) : {...EMPTY_FORM};

export const toPatchProjectRequest = (
  initial: Project | ProjectFormData,
  form: ProjectFormData,
  expectedUpdatedAt: string,
): ProjectPatchRequest => {
  const patch: ProjectPatchRequest = {expectedUpdatedAt};
  const initialForm = 'id' in initial ? projectToFormData(initial) : initial;
  const nextName = form.name.trim();
  const nextDescription = normalizeOptional(form.description) || null;
  const nextConfluenceUrl = normalizeOptional(form.confluenceUrl) || null;
  const nextJiraProjectKey = normalizeOptional(form.jiraProjectKey) || null;

  if (nextName !== initialForm.name.trim()) patch.name = nextName;
  if (nextDescription !== (initialForm.description.trim() || null)) patch.description = nextDescription;
  if (nextConfluenceUrl !== (initialForm.confluenceUrl.trim() || null)) patch.confluenceUrl = nextConfluenceUrl;
  if (nextJiraProjectKey !== (initialForm.jiraProjectKey.trim() || null)) patch.jiraProjectKey = nextJiraProjectKey;
  return patch;
};

const sameForm = (left: ProjectFormData, right: ProjectFormData): boolean => (
  left.name === right.name
  && left.description === right.description
  && left.confluenceUrl === right.confluenceUrl
  && left.jiraProjectKey === right.jiraProjectKey
);

export interface ProjectFormModalProps {
  isOpen: boolean;
  mode: 'create' | 'edit';
  project?: Project | null;
  isSubmitting: boolean;
  error?: ProjectApiErrorInfo | null;
  onClose: () => void;
  onSubmit: (form: ProjectFormData, initialForm: ProjectFormData) => void;
}

export const ProjectFormModal = ({
  isOpen,
  mode,
  project = null,
  isSubmitting,
  error = null,
  onClose,
  onSubmit,
}: ProjectFormModalProps) => {
  const [initialForm, setInitialForm] = useState<ProjectFormData>(() => projectToFormData(project));
  const [form, setForm] = useState<ProjectFormData>(() => projectToFormData(project));
  const [errors, setErrors] = useState<ProjectFormErrors>({});
  const wasOpenRef = useRef(false);
  const formIdentityRef = useRef<string | null>(null);

  useEffect(() => {
    if (!isOpen) {
      wasOpenRef.current = false;
      return;
    }

    const identity = `${mode}:${project?.id ?? 'new'}`;
    if (!wasOpenRef.current || formIdentityRef.current !== identity) {
      const nextInitialForm = projectToFormData(project);
      setInitialForm(nextInitialForm);
      setForm(nextInitialForm);
      setErrors({});
      formIdentityRef.current = identity;
    }
    wasOpenRef.current = true;
  }, [isOpen, mode, project?.id]);

  const dirty = !sameForm(form, initialForm);
  const fieldErrors = {...errors, ...(error?.fieldErrors ?? {})};

  const requestClose = async () => {
    if (isSubmitting) return;
    if (dirty) {
      const confirmed = await confirmAction({
        title: 'Несохранённые изменения',
        message: 'Закрыть форму и потерять введённые данные?',
        confirmLabel: 'Закрыть',
        tone: 'warning',
      });
      if (!confirmed) return;
    }
    onClose();
  };

  const update = (field: ProjectFormField, value: string) => {
    setForm((current) => ({...current, [field]: value}));
    setErrors((current) => ({...current, [field]: undefined}));
  };

  const submit = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const nextErrors = validateProjectForm(form);
    setErrors(nextErrors);
    if (Object.keys(nextErrors).length > 0) return;
    onSubmit(form, initialForm);
  };

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={() => { void requestClose(); }}
      title={mode === 'edit' ? 'Редактировать проект' : 'Создать проект'}
      maxWidth="560px"
    >
      <form className={styles.form} onSubmit={submit} noValidate>
        {error && !Object.keys(fieldErrors).length && (
          <p className={styles.formError} role="alert">{error.message}</p>
        )}
        <FormGroup label="Название" required error={fieldErrors.name}>
          <Input
            id="project-name"
            aria-label="Название проекта"
            value={form.name}
            maxLength={255}
            autoFocus
            onChange={(event) => update('name', event.target.value)}
            error={Boolean(fieldErrors.name)}
          />
        </FormGroup>
        <FormGroup label="Описание" hint="До 10000 символов" error={fieldErrors.description}>
          <Textarea
            id="project-description"
            aria-label="Описание проекта"
            value={form.description}
            maxLength={MAX_DESCRIPTION_LENGTH}
            rows={4}
            onChange={(event) => update('description', event.target.value)}
            error={Boolean(fieldErrors.description)}
          />
        </FormGroup>
        <FormGroup label="Ключ проекта в Jira" error={fieldErrors.jiraProjectKey}>
          <Input
            id="project-jira-key"
            aria-label="Ключ проекта в Jira"
            value={form.jiraProjectKey}
            maxLength={50}
            onChange={(event) => update('jiraProjectKey', event.target.value)}
            error={Boolean(fieldErrors.jiraProjectKey)}
          />
        </FormGroup>
        <FormGroup label="Confluence URL" hint="Только http или https" error={fieldErrors.confluenceUrl}>
          <Input
            id="project-confluence-url"
            aria-label="Confluence URL"
            type="url"
            value={form.confluenceUrl}
            maxLength={1024}
            onChange={(event) => update('confluenceUrl', event.target.value)}
            error={Boolean(fieldErrors.confluenceUrl)}
          />
        </FormGroup>
        <div className={styles.actions}>
          <Button type="button" variant="outline" disabled={isSubmitting} onClick={() => { void requestClose(); }}>
            Отмена
          </Button>
          <Button type="submit" loading={isSubmitting}>
            {mode === 'edit' ? 'Сохранить' : 'Создать'}
          </Button>
        </div>
      </form>
    </ModalOverlay>
  );
};
