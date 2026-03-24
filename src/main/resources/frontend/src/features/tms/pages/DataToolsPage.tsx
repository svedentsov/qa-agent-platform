import React, { useState } from 'react';
import { usePageTitleStore } from '../../../state/usePageTitleStore';
import { RagTestDataGenerator } from '../components/RagTestDataGenerator';
import { PiiAnonymizer } from '../components/PiiAnonymizer';
import { ConversationalDataGenerator } from '../components/ConversationalDataGenerator';
import { SectionHeader, Heading, ToggleGroup, ToggleOption } from '../../../components';
import styles from './DataToolsPage.module.css';

type ToolTab = 'rag-generator' | 'pii-anonymizer' | 'test-data-generator';

const TABS: ToggleOption[] = [
  { id: 'rag-generator', label: 'RAG Test Data' },
  { id: 'pii-anonymizer', label: 'PII Anonymizer' },
  { id: 'test-data-generator', label: 'Сгенерировать данные' }
];

const TAB_TITLES: Record<ToolTab, string> = {
  'rag-generator': 'Генератор тестовых данных для RAG',
  'pii-anonymizer': 'Анонимизатор персональных данных',
  'test-data-generator': 'Генератор тестовых данных'
};

export const DataToolsPage: React.FC = () => {
  const [activeTab, setActiveTab] = useState<ToolTab>('rag-generator');
  const setTitle = usePageTitleStore(state => state.setTitle);

  React.useEffect(() => {
    setTitle(TAB_TITLES[activeTab] || 'Инструменты данных');
    return () => setTitle(null);
  }, [activeTab, setTitle]);

  const handleTabChange = (tabId: string) => {
    setActiveTab(tabId as ToolTab);
  };

  return (
    <div className={styles.container}>
      <SectionHeader
        isPageHeader
        title={<Heading level={2}>🛠️ Инструменты работы с данными</Heading>}
        actions={
          <ToggleGroup
            options={TABS}
            activeOption={activeTab}
            onChange={handleTabChange}
          />
        }
      />
      
      <div className={styles.content}>
        {activeTab === 'test-data-generator' && (
          <ConversationalDataGenerator />
        )}
        
        {activeTab === 'rag-generator' && (
          <RagTestDataGenerator />
        )}
        
        {activeTab === 'pii-anonymizer' && (
          <PiiAnonymizer />
        )}
      </div>
    </div>
  );
};

export default DataToolsPage;