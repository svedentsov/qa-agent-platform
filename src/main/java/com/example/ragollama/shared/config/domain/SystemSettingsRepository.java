package com.example.ragollama.shared.config.domain;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SystemSettingsRepository extends ReactiveCrudRepository<SystemSetting, String> {
}
