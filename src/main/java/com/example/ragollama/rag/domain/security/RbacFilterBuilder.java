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

@Slf4j
@Component
@RequiredArgsConstructor
public class RbacFilterBuilder {

    private final SecurityContextAccessor securityContext;

    public Mono<Expression> buildSecureFilter(Expression businessFilter) {
        return Mono.zip(securityContext.getCurrentUsername(), securityContext.getCurrentRoles())
                .map(tuple -> {
                    String username = tuple.getT1();
                    List<String> roles = tuple.getT2();

                    Expression publicFilter = new Filter.Expression(
                            Filter.ExpressionType.EQ,
                            new Key("is_public"),
                            new Value(true)
                    );

                    Expression ownerFilter = new Filter.Expression(
                            Filter.ExpressionType.EQ,
                            new Key("owner"),
                            new Value(username)
                    );

                    Expression roleFilter = null;
                    if (!roles.isEmpty()) {
                        roleFilter = new Filter.Expression(
                                Filter.ExpressionType.IN,
                                new Key("allowed_roles"),
                                new Value(roles)
                        );
                    }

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
