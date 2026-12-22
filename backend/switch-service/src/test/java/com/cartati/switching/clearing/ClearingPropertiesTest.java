package com.cartati.switching.clearing;

import com.cartati.switching.clearing.config.ClearingProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ClearingPropertiesTest {

    @Test
    void defaultExchangeIsTheOneOfTheContractAndOfIssuerService() {
        // contracts/events/clearing.file.ready.schema.json: "EXCHANGE: clearing"; issuer-service binds to "clearing".
        ClearingProperties props = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("cartati.clearing", ClearingProperties.class);

        assertThat(props.events().exchange()).isEqualTo("clearing");
    }
}
