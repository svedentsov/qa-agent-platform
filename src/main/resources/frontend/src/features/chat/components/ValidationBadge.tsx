import React, { FC } from 'react';
import { ShieldCheck, ShieldAlert, FileSearch } from 'lucide-react';
import { ValidationReport } from '../../../types';
import { Tooltip } from '../../../components/Tooltip';
import styles from './ValidationBadge.module.css';

interface ValidationBadgeProps {
  report: ValidationReport;
}

export const ValidationBadge: FC<ValidationBadgeProps> = ({ report }) => {
  if (report.isValid) {
    return (
        <div className={`${styles.badge} ${styles.valid}`} title="Ответ прошел проверку ИИ-критика на отсутствие галлюцинаций.">
            <ShieldCheck size={12} />
            <span>Проверено</span>
        </div>
    );
  }

  const tooltipContent = (
      <div className={styles.tooltip}>
          <h4>Замечания ИИ-критика:</h4>
          <ul>
              {report.findings.map((f, i) => (
                  <li key={i}>{f.description}</li>
              ))}
          </ul>
      </div>
  );

  return (
      <Tooltip content={tooltipContent} position="top">
          <div className={`${styles.badge} ${styles.invalid}`}>
              <ShieldAlert size={12} />
              <span>Есть замечания</span>
          </div>
      </Tooltip>
  );
};
