import {Badge} from '../../../components';
import type {ProjectStatus} from '../projectTypes';

export const ProjectStatusBadge = ({status}: {status: ProjectStatus}) => (
  <Badge variant={status === 'ACTIVE' ? 'success' : 'neutral'}>
    {status === 'ACTIVE' ? 'Активен' : 'В архиве'}
  </Badge>
);
