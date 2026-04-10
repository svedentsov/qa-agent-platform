package com.svedentsov.qa.agent.analytics.domain;

import com.svedentsov.qa.agent.config.CostProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CostEstimationService {

    private final CostProperties properties;

    public double calculateRemediationCost(int devHours) {
        return devHours * properties.perDevHour();
    }

    public double calculateInactionCost(int supportTickets) {
        return supportTickets * properties.perSupportTicket();
    }
}
