import React from 'react';
import {usePushQualityHost} from './platform/PushQualityHost';
import {pushQualityPlatformTransport} from './platform/pushQualityPlatformTransport';
import {matchPushQualityFeatureRoute} from './pushQualityRouteManifest';

/** Single host entry for the Push Quality routes owned by this feature. */
export const PushQualityFeature: React.FC = () => {
    const host = usePushQualityHost(pushQualityPlatformTransport);
    const {pathname} = host.router;
    const route = matchPushQualityFeatureRoute(pathname);

    if (!route) return null;

    const RoutePage = route.Page;
    return <RoutePage key={`${route.id}:${pathname}`} {...route.props}/>;
};

export default PushQualityFeature;
