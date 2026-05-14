UPDATE schedule_resource_pools
SET name = CASE code
    WHEN 'GPU_POOL' THEN 'Пул GPU'
    WHEN 'VECTOR_DB_PROD' THEN 'Векторная БД (прод)'
    WHEN 'WORKER_POOL' THEN 'Пул обработчиков'
    ELSE name
END
WHERE code IN ('GPU_POOL', 'VECTOR_DB_PROD', 'WORKER_POOL');
