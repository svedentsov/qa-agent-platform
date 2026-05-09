import React from 'react';
import {
  BudgetDto,
  CostAnomalyDto,
  EfficiencyIndexDto,
  EfficiencyRecommendationDto,
  TokenComplianceDto,
} from '../../types';
import { BudgetCard } from '../right-rail/BudgetCard';
import { TokenComplianceCard } from '../right-rail/TokenComplianceCard';
import { CostAnomaliesCard } from '../right-rail/CostAnomaliesCard';
import { EfficiencyRecommendationsCard } from '../right-rail/EfficiencyRecommendationsCard';
import { EfficiencyIndexCard } from '../right-rail/EfficiencyIndexCard';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface SidebarInsightsProps {
  budget?: BudgetDto | null;
  tokenCompliance?: TokenComplianceDto | null;
  anomalies: CostAnomalyDto[];
  recommendations: EfficiencyRecommendationDto[];
  efficiencyIndex?: EfficiencyIndexDto | null;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
  onAnomalyDrillDown?: (anomaly: CostAnomalyDto) => void;
  onRecommendationDrillDown?: (recommendation: EfficiencyRecommendationDto) => void;
}

export const SidebarInsights: React.FC<SidebarInsightsProps> = ({
  budget,
  tokenCompliance,
  anomalies,
  recommendations,
  efficiencyIndex,
  isLoading = false,
  errorMessage,
  onRetry,
  onAnomalyDrillDown,
  onRecommendationDrillDown,
}) => {
  return (
    <div className={styles.sidebarColumn}>
      <BudgetCard budget={budget} isLoading={isLoading} errorMessage={errorMessage} onRetry={onRetry} />
      <TokenComplianceCard tokenCompliance={tokenCompliance} isLoading={isLoading} errorMessage={errorMessage} onRetry={onRetry} />
      <CostAnomaliesCard
        anomalies={anomalies}
        isLoading={isLoading}
        errorMessage={errorMessage}
        onRetry={onRetry}
        onDrillDown={onAnomalyDrillDown}
      />
      <EfficiencyRecommendationsCard
        recommendations={recommendations}
        isLoading={isLoading}
        errorMessage={errorMessage}
        onRetry={onRetry}
        onDrillDown={onRecommendationDrillDown}
      />
      <EfficiencyIndexCard
        efficiencyIndex={efficiencyIndex}
        isLoading={isLoading}
        errorMessage={errorMessage}
        onRetry={onRetry}
      />
    </div>
  );
};
