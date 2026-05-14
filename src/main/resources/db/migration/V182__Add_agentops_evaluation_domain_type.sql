ALTER TABLE agentops_evaluation_domains
    ADD COLUMN IF NOT EXISTS domain_type VARCHAR(32);

UPDATE agentops_evaluation_domains
SET domain_type = CASE
    WHEN code IN ('customer-support', 'finance', 'compliance', 'security') THEN 'business'
    WHEN code IN ('rag', 'workflow', 'workflow-automation', 'qa', 'tms-qa') THEN 'technical'
    WHEN code IN ('internal-tools', 'research') THEN 'internal'
    ELSE 'business'
END
WHERE domain_type IS NULL OR domain_type = '';

ALTER TABLE agentops_evaluation_domains
    ALTER COLUMN domain_type SET DEFAULT 'business';

ALTER TABLE agentops_evaluation_domains
    ADD CONSTRAINT chk_agentops_evaluation_domains_domain_type
        CHECK (domain_type IN ('business', 'technical', 'internal'));
