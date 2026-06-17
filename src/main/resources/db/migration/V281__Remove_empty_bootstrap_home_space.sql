DELETE FROM knowledge_spaces ks
WHERE ks.name = 'Home'
  AND ks.created_by IN ('system', 'platform-bootstrap')
  AND NOT EXISTS (
      SELECT 1
      FROM knowledge_pages kp
      WHERE kp.space_id = ks.id
  )
  AND NOT EXISTS (
      SELECT 1
      FROM file_metadata fm
      WHERE fm.space_id = ks.id
  )
  AND NOT EXISTS (
      SELECT 1
      FROM knowledge_page_tree_nodes node
      WHERE node.space_id = ks.id
  )
  AND NOT EXISTS (
      SELECT 1
      FROM knowledge_decomposition_runs run
      WHERE run.space_id = ks.id
  )
  AND NOT EXISTS (
      SELECT 1
      FROM knowledge_decomposition_categories category
      WHERE category.space_id = ks.id
  )
  AND NOT EXISTS (
      SELECT 1
      FROM artifact_skills skill
      WHERE skill.space_id = ks.id
  )
  AND NOT EXISTS (
      SELECT 1
      FROM artifact_validators validator
      WHERE validator.space_id = ks.id
  )
  AND NOT EXISTS (
      SELECT 1
      FROM agent_templates template
      WHERE template.space_id = ks.id
  );
