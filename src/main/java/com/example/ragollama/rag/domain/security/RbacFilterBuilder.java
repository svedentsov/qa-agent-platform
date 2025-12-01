package com.example.ragollama.rag.domain.security;

import com.example.ragollama.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.Filter.Expression;
import org.springframework.ai.vectorstore.filter.Filter.Key;
import org.springframework.ai.vectorstore.filter.Filter.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Строитель фильтров безопасности для RAG.
 * Гарантирует, что пользователь увидит только те документы, к которым у него есть доступ.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RbacFilterBuilder {

    private final SecurityContextAccessor securityContext;

    /**
     * Строит выражение фильтра, объединяющее бизнес-фильтры и фильтры безопасности.
     *
     * @param businessFilter Исходный фильтр от бизнес-логики (может быть null).
     * @return Mono с финальным выражением фильтра.
     */
    public Mono<Expression> buildSecureFilter(Expression businessFilter) {
        return Mono.zip(securityContext.getCurrentUsername(), securityContext.getCurrentRoles())
                .map(tuple -> {
                    String username = tuple.getT1();
                    List<String> roles = tuple.getT2();

                    // 1. Публичные документы: metadata.is_public == true
                    Expression publicFilter = new Filter.Expression(
                            Filter.ExpressionType.EQ,
                            new Key("is_public"),
                            new Value(true)
                    );

                    // 2. Личные документы: metadata.owner == username
                    Expression ownerFilter = new Filter.Expression(
                            Filter.ExpressionType.EQ,
                            new Key("owner"),
                            new Value(username)
                    );

                    // 3. Ролевой доступ: metadata.allowed_roles IN [user_roles]
                    // pgvector/Spring AI фильтры пока ограничены.
                    // Часто используется `metadata.allowed_roles` как список строк.
                    // Spring AI Filter API поддерживает оператор IN.
                    Expression roleFilter = null;
                    if (!roles.isEmpty()) {
                        roleFilter = new Filter.Expression(
                                Filter.ExpressionType.IN,
                                new Key("allowed_roles"),
                                new Value(roles)
                        );
                    }

                    // Объединяем условия безопасности через OR: (public OR owner OR role)
                    Expression securityFilter = new Filter.Expression(
                            Filter.ExpressionType.OR,
                            publicFilter,
                            ownerFilter
                    );

                    if (roleFilter != null) {
                        securityFilter = new Filter.Expression(
                                Filter.ExpressionType.OR,
                                securityFilter,
                                roleFilter
                        );
                    }

                    // Объединяем с бизнес-фильтром через AND: (business) AND (security)
                    if (businessFilter != null) {
                        return new Filter.Expression(
                                Filter.ExpressionType.AND,
                                businessFilter,
                                securityFilter
                        );
                    }

                    return securityFilter;
                });
    }
}
