-- Fix sort_order column if needed (V84 had checksum issues)
DO $$ 
BEGIN
    -- Check if column doesn't exist and add it
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns 
                   WHERE table_name = 'test_case_projects' AND column_name = 'sort_order') THEN
        ALTER TABLE test_case_projects ADD COLUMN sort_order INTEGER DEFAULT 0;
    END IF;
END $$;

-- Update existing projects to have sequential sort_order based on created_at
UPDATE test_case_projects 
SET sort_order = subquery.row_num
FROM (
    SELECT id, ROW_NUMBER() OVER (ORDER BY created_at) as row_num
    FROM test_case_projects
) AS subquery
WHERE test_case_projects.id = subquery.id;

-- Create index for sorting if not exists
DO $$
BEGIN
    IF to_regclass('public.idx_test_case_projects_sort_order') IS NULL THEN
        CREATE INDEX idx_test_case_projects_sort_order
        ON test_case_projects(sort_order, created_at);
    END IF;
END $$;
