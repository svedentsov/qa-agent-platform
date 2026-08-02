import React from 'react';
import { PushQualityRowWorkspace } from './PushQualityRowWorkspace';

export const PushQualityRowPage: React.FC<
  React.ComponentProps<typeof PushQualityRowWorkspace>
> = (props) => <PushQualityRowWorkspace {...props} />;
