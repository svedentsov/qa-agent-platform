-- Add sort_order column to test_case_projects for project reordering
DO $$ 
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns 
                   WHERE table_name = 'test_case_projects' AND column_name = 'sort_order') THEN
        ALTER TABLE test_case_projects ADD COLUMN sort_order INTEGER DEFAULT 0;
    END IF;
END $$;

-- Update existing projects to have sequential sort_order based on created_at (only if sort_order is 0 for all)
UPDATE test_case_projects 
SET sort_order = subquery.row_num
FROM (
    SELECT id, ROW_NUMBER() OVER (ORDER BY created_at) as row_num
    FROM test_case_projects
) AS subquery
WHERE test_case_projects.id = subquery.id;

-- Create index for sorting
CREATE INDEX IF NOT EXISTS idx_test_case_projects_sort_order 
ON test_case_projects(sort_order, created_at);
