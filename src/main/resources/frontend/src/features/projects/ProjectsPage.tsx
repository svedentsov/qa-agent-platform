import {ProjectsCatalogPage} from './pages/ProjectsPage';
import {ProjectDetailsPage} from './pages/ProjectDetailsPage';
import {isProjectDetailPath, parseProjectId} from './projectNavigation';
import {useRouter} from '../../hooks/useRouter';

/** Route adapter kept thin so the application can continue using its existing router. */
export const ProjectsPage = () => {
  const {pathname} = useRouter();
  return isProjectDetailPath(pathname)
    ? <ProjectDetailsPage projectId={parseProjectId(pathname)} />
    : <ProjectsCatalogPage />;
};
