-- Keep API-version filtering inside the canonical PRODUCT projection.
-- The base transport table remains invisible to user-facing query adapters.

CREATE VIEW push_quality_product_runs_v1_api
WITH (security_invoker = true)
AS
SELECT product.*,
       transport.audit_api_version
  FROM push_quality_product_runs_v1 product
  JOIN push_evaluation_runs transport
    ON transport.project_id = product.project_id
   AND transport.id = product.id;

REVOKE ALL ON TABLE push_quality_product_runs_v1_api FROM PUBLIC;

DO $push_quality_product_runs_v1_api_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON TABLE push_quality_product_runs_v1_api FROM qa_runtime;
        GRANT SELECT ON TABLE push_quality_product_runs_v1_api TO qa_runtime;
    END IF;
END
$push_quality_product_runs_v1_api_acl$;

COMMENT ON VIEW push_quality_product_runs_v1_api IS
    'Canonical PRODUCT run projection extended with immutable negotiated audit API version.';
