ALTER TABLE public.push_quality_dataset_items ADD COLUMN campaign_context TEXT;
COMMENT ON COLUMN public.push_quality_dataset_items.campaign_context IS
    'Exact source campaign context. Separate from campaign type; copied into future immutable revisions.';
