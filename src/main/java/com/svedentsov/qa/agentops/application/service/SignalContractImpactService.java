package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.SignalContractResponse;
import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractConsumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SignalContractImpactService {

    private final AgentOpsJsonService jsonService;

    public SignalContractResponse.SignalContractImpactDto buildImpact(
            List<AgentOpsSignalContractConsumer> consumers,
            List<SignalContractResponse.SignalContractFieldChangeDto> changes
    ) {
        boolean hasBreakingChanges = changes.stream().anyMatch(SignalContractResponse.SignalContractFieldChangeDto::breaking);
        List<SignalContractResponse.SignalContractConsumerDto> mappedConsumers = consumers.stream()
                .map(consumer -> mapConsumer(consumer, hasBreakingChanges))
                .toList();

        return SignalContractResponse.SignalContractImpactDto.builder()
                .totalConsumers(mappedConsumers.size())
                .metrics(bucket(mappedConsumers, "metric"))
                .profiles(bucket(mappedConsumers, "evaluation_profile"))
                .checks(bucket(mappedConsumers, "quality_rule"))
                .impactedConsumers(mappedConsumers.stream()
                        .filter(SignalContractResponse.SignalContractConsumerDto::requiresUpdate)
                        .toList())
                .build();
    }

    public SignalContractResponse.SignalContractConsumerDto mapConsumer(AgentOpsSignalContractConsumer consumer, boolean forceRequiresUpdate) {
        boolean requiresUpdate = consumer.isRequiresUpdate()
                || (forceRequiresUpdate && !"source_health".equals(consumer.getConsumerType()));
        return SignalContractResponse.SignalContractConsumerDto.builder()
                .id(consumer.getId())
                .consumerType(consumer.getConsumerType())
                .consumerId(consumer.getConsumerId())
                .consumerCode(consumer.getConsumerCode())
                .consumerName(consumer.getConsumerName())
                .relationRole(consumer.getRelationRole())
                .impactLevel(consumer.getImpactLevel())
                .requiresUpdate(requiresUpdate)
                .details(jsonService.toMap(consumer.getDetails()))
                .build();
    }

    private SignalContractResponse.ImpactBucketDto bucket(
            List<SignalContractResponse.SignalContractConsumerDto> consumers,
            String type
    ) {
        List<SignalContractResponse.SignalContractConsumerDto> scoped = consumers.stream()
                .filter(consumer -> type.equals(consumer.consumerType()))
                .toList();
        int requireUpdate = (int) scoped.stream().filter(SignalContractResponse.SignalContractConsumerDto::requiresUpdate).count();
        return SignalContractResponse.ImpactBucketDto.builder()
                .total(scoped.size())
                .requireUpdate(requireUpdate)
                .compatible(scoped.size() - requireUpdate)
                .build();
    }
}
