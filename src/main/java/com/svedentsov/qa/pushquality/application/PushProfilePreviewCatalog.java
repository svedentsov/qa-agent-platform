package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .ExpectedFinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewSource;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .SyntheticExample;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Small versioned corpus that is safe to expose in the builder UI. */
@Component
public final class PushProfilePreviewCatalog {

    private final List<SyntheticExample> examples = List.of(
            new SyntheticExample(
                    "promo-deadline",
                    "Скидка с ограниченным сроком",
                    new PreviewSource(
                            "Только сегодня — скидка 40%",
                            "Успейте заказать: предложение исчезнет в полночь."
                    ),
                    List.of(
                            expected(
                                    "DISCOUNT_PRESENT",
                                    "Скидка требует разрешения профиля"
                            ),
                            expected(
                                    "LIMITED_URGENCY_PRESENT",
                                    "Ограниченная срочность требует проверки"
                            )
                    )
            ),
            new SyntheticExample(
                    "service-status",
                    "Понятное сервисное сообщение",
                    new PreviewSource(
                            "Заказ передан курьеру",
                            "Доставка ожидается сегодня с 18:00 до 20:00."
                    ),
                    List.of()
            ),
            new SyntheticExample(
                    "winback-pressure",
                    "Давление при возврате пользователя",
                    new PreviewSource(
                            "Последний шанс вернуть бонус",
                            "Вернитесь сейчас, иначе навсегда потеряете лучшую выгоду."
                    ),
                    List.of(
                            expected(
                                    "PRESSURE_LANGUAGE",
                                    "Формулировка создаёт давление"
                            ),
                            expected(
                                    "UNVERIFIABLE_CLAIM",
                                    "Обещание требует подтверждения"
                            )
                    )
            )
    );

    public List<SyntheticExample> examples() {
        return examples;
    }

    public Optional<SyntheticExample> find(String exampleId) {
        Objects.requireNonNull(exampleId, "exampleId");
        return examples.stream()
                .filter(example -> example.id().equals(exampleId))
                .findFirst();
    }

    private static ExpectedFinding expected(
            String code,
            String label
    ) {
        return new ExpectedFinding(code, label);
    }
}
