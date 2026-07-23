import React from 'react';
import { tokens } from '@fluentui/react-components';
import { Cell, Pie, PieChart, ResponsiveContainer } from 'recharts';
import { TokenComplianceDto } from '../../types';
import { formatNumber } from '../../utils/formatters';
import { Panel } from '../molecules/Panel';
import styles from '../../styles/ObservabilityDashboard.module.css';
import { Button } from '@fluentui/react-components';

interface TokenComplianceCardProps {
  tokenCompliance?: TokenComplianceDto | null;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

export const TokenComplianceCard: React.FC<TokenComplianceCardProps> = ({
  tokenCompliance,
  isLoading = false,
  errorMessage,
  onRetry,
}) => {
  const [showDetails, setShowDetails] = React.useState(false);

  if (isLoading) {
    return (
      <Panel title="Соответствие токенов">
        <div className={styles.loadingState}>Загрузка комплаенса...</div>
      </Panel>
    );
  }

  if (errorMessage) {
    return (
      <Panel title="Соответствие токенов">
        <div className={styles.errorState}>
          <div>Ошибка загрузки комплаенса: {errorMessage}</div>
          {onRetry && (
            <Button type="button" className={styles.secondaryButton} onClick={onRetry}>
              Повторить
            </Button>
          )}
        </div>
      </Panel>
    );
  }

  if (!tokenCompliance) {
    return (
      <Panel title="Соответствие токенов">
        <div className={styles.emptyState}>Данные по токенам пока не получены.</div>
      </Panel>
    );
  }

  const tokenComplianceData = [
    { name: 'В пределах', value: tokenCompliance.inLimitTokens, color: tokens.colorPaletteGreenBackground3 },
    { name: 'Превышение', value: tokenCompliance.overLimitTokens, color: tokens.colorPaletteRedBackground3 },
  ];

  return (
    <Panel
      title="Соответствие токенов"
      action={
        <Button
          type="button"
          className={styles.linkButton}
          aria-label={showDetails ? 'Скрыть детали соответствия токенов' : 'Подробнее о соответствии токенов'}
          onClick={() => setShowDetails((prev) => !prev)}
        >
          {showDetails ? 'Скрыть' : 'Подробнее'}
        </Button>
      }
    >
      <div className={styles.stack}>
        <div
          className={styles.donutWrap}
          role="img"
          aria-label={`Соответствие токенов: ${formatNumber(tokenCompliance.inLimitTokens)} в пределах лимита, ${formatNumber(tokenCompliance.overLimitTokens)} с превышением.`}
        >
          <ResponsiveContainer width="100%" height={150}>
            <PieChart>
              <Pie
                data={tokenComplianceData}
                dataKey="value"
                nameKey="name"
                cx="50%"
                cy="50%"
                innerRadius={42}
                outerRadius={62}
                paddingAngle={2}
                isAnimationActive={false}
              >
                {tokenComplianceData.map((entry) => (
                  <Cell key={entry.name} fill={entry.color} />
                ))}
              </Pie>
            </PieChart>
          </ResponsiveContainer>
        </div>
        <div className={styles.metricRow}>
          <span>В пределах</span>
          <strong>{tokenCompliance.inLimitPercent.toFixed(1)}%</strong>
        </div>
        <div className={styles.metricHint}>
          <span>
            <span className={styles.dotSuccess} /> {formatNumber(tokenCompliance.inLimitTokens)} в пределах
          </span>
          <span>
            <span className={styles.dotDanger} /> {formatNumber(tokenCompliance.overLimitTokens)} превышение
          </span>
        </div>
        {showDetails ? (
          <div className={styles.metricHint}>
            <span>Доля в пределах: {tokenCompliance.inLimitPercent.toFixed(1)}%</span>
            <span>Доля превышений: {(100 - tokenCompliance.inLimitPercent).toFixed(1)}%</span>
          </div>
        ) : null}
      </div>
    </Panel>
  );
};
