package com.codeasysolutions.pay.provider;

import com.codeasysolutions.pay.domain.ProviderType;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class PaymentProviderRegistry {

    private final Map<ProviderType, PaymentProvider> providers;

    public PaymentProviderRegistry(List<PaymentProvider> providers) {
        Map<ProviderType, PaymentProvider> map = new EnumMap<>(ProviderType.class);
        for (PaymentProvider p : providers) {
            map.put(p.type(), p);
        }
        this.providers = Map.copyOf(map);
    }

    public PaymentProvider get(ProviderType type) {
        PaymentProvider p = providers.get(type);
        if (p == null) {
            throw new IllegalArgumentException("No implementation registered for provider: " + type);
        }
        return p;
    }

    public boolean has(ProviderType type) {
        return providers.containsKey(type);
    }
}
