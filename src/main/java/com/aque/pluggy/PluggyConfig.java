package com.aque.pluggy;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

@Configuration
public class PluggyConfig {

    public static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    // a data da sincronização decide o filtro de posição parada: vem de um Clock pra ser testável
    @Bean
    public Clock clock() {
        return Clock.system(ZONE);
    }
}
