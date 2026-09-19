-- A project name is one platform-wide identifier: surrounding whitespace and
-- letter case must not create a second project. Existing local data was
-- checked before this migration is introduced; the application rejects blank
-- names and uses the same normalized comparison for reads and writes.
CREATE UNIQUE INDEX uq_test_case_projects_normalized_name
    ON test_case_projects ((LOWER(BTRIM(name))));
