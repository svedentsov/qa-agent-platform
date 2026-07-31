-- Fresh one-shot acceptance pool for a changed semantic implementation
-- fingerprint. The v5 held-out template families and normalized structural
-- fingerprints are independently authored and disjoint from exposed v4.
INSERT INTO push_semantic_acceptance_corpora (
    id, task_type, corpus_version, manifest_digest,
    oracle_version, locale, pool_status
) VALUES
    ('00000000-0000-0000-0000-00000000b001', 'CLAIM_EXTRACT',
     'push-semantic-ru-oracle-corpus-v5',
     'c0a533e70850537b614c68745efb37c32afe0e0c5eb16297bb0ace893053f78e',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE'),
    ('00000000-0000-0000-0000-00000000b002', 'LANGUAGE_RELATION_EVALUATE',
     'push-semantic-ru-oracle-corpus-v5',
     'c0a533e70850537b614c68745efb37c32afe0e0c5eb16297bb0ace893053f78e',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE'),
    ('00000000-0000-0000-0000-00000000b003', 'TONE_SAFETY_CLASSIFY',
     'push-semantic-ru-oracle-corpus-v5',
     'c0a533e70850537b614c68745efb37c32afe0e0c5eb16297bb0ace893053f78e',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE'),
    ('00000000-0000-0000-0000-00000000b004', 'FINDING_VERIFY',
     'push-semantic-ru-oracle-corpus-v5',
     'c0a533e70850537b614c68745efb37c32afe0e0c5eb16297bb0ace893053f78e',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE'),
    ('00000000-0000-0000-0000-00000000b005', 'REMEDIATION_PLAN',
     'push-semantic-ru-oracle-corpus-v5',
     'c0a533e70850537b614c68745efb37c32afe0e0c5eb16297bb0ace893053f78e',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE');
