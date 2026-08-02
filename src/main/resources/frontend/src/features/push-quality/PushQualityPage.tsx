import React from 'react';
import { PushQualityWorkspace } from './PushQualityWorkspace';

export const PushQualityPage: React.FC<
  React.ComponentProps<typeof PushQualityWorkspace>
> = (props) => <PushQualityWorkspace {...props} />;
