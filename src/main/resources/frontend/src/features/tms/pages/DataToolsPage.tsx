import React, { useState } from 'react';
import { usePageTitleStore } from '../../../state/usePageTitleStore';
import { RagTestDataGenerator } from '../components/RagTestDataGenerator';
import { PiiAnonymizer } from '../components/PiiAnonymizer';
import { ConversationalDataGenerator } from '../components/ConversationalDataGenerator';
import { SectionHeader, Heading, Tabs } from '../../../components';
import styles from './DataToolsPage.module.css';

type ToolTab = 'rag-generator' | 'pii-anonymizer' | 'test-data-generator';

const TABS = [
  { id: 'rag-generator', label: '🧪 RAG Test Data', title: 'Генератор тестовых данных для RAG' },
  { id: 'pii-anonymizer', label: '🔒 PII Anonymizer', title: 'Анонимизатор персональных данных' },
  { id: 'test-data-generator', label: '🧪 Сгенерировать данные', title: 'Генератор тестовых данных' }
];

export const DataToolsPage: React.FC = () => {
  const [activeTab, setActiveTab] = useState<ToolTab>('rag-generator');
  const setTitle = usePageTitleStore(state => state.setTitle);

  React.useEffect(() => {
    const activeTabInfo = TABS.find(t => t.id === activeTab);
    setTitle(activeTabInfo?.title || 'Инструменты данных');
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
          <Tabs
            tabs={TABS}
            activeTab={activeTab}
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