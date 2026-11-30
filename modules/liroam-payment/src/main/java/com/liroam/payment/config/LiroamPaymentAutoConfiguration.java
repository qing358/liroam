package com.liroam.payment.config;

import java.time.Clock;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.config.LiroamCommonAutoConfiguration;
import com.liroam.common.crypto.SensitiveCipher;
import com.liroam.common.web.UserFacingException;
import com.liroam.payment.ChannelConfigDefaultProvider;
import com.liroam.payment.OrderSettlementPort;
import com.liroam.payment.PaymentChannelAdapter;
import com.liroam.payment.PaymentChannelRegistry;
import com.liroam.payment.PaymentChannelStore;
import com.liroam.payment.PaymentCoordinator;
import com.liroam.payment.PaymentRoutingService;

import tools.jackson.databind.json.JsonMapper;

@AutoConfiguration(after = LiroamCommonAutoConfiguration.class)
public class LiroamPaymentAutoConfiguration {

    @Bean
    PaymentChannelRegistry liroamPaymentChannelRegistry(ObjectProvider<PaymentChannelAdapter> adapters) {
        return new PaymentChannelRegistry(adapters.orderedStream().toList());
    }

    @Bean
    PaymentChannelStore liroamPaymentChannelStore(
            JdbcClient liroamJdbcClient,
            PlatformTransactionManager transactionManager,
            SensitiveCipher liroamSensitiveCipher,
            PaymentChannelRegistry liroamPaymentChannelRegistry,
            ObjectProvider<ChannelConfigDefaultProvider> defaultProviders) {
        return new PaymentChannelStore(
                liroamJdbcClient,
                new TransactionTemplate(transactionManager),
                liroamSensitiveCipher,
                liroamPaymentChannelRegistry,
                defaultProviders.orderedStream().toList(),
                JsonMapper.shared(),
                Clock.systemUTC());
    }

    @Bean
    PaymentRoutingService liroamPaymentRoutingService(
            JdbcClient liroamJdbcClient,
            PlatformTransactionManager transactionManager,
            PaymentChannelRegistry liroamPaymentChannelRegistry,
            PaymentChannelStore liroamPaymentChannelStore,
            AuditLog liroamAuditLog,
            Environment env) {
        return new PaymentRoutingService(
                liroamJdbcClient,
                new TransactionTemplate(transactionManager),
                liroamPaymentChannelRegistry,
                liroamPaymentChannelStore,
                liroamAuditLog,
                env,
                Clock.systemUTC());
    }

    @Bean
    PaymentCoordinator liroamPaymentCoordinator(
            JdbcClient liroamJdbcClient,
            PlatformTransactionManager transactionManager,
            PaymentChannelRegistry liroamPaymentChannelRegistry,
            PaymentChannelStore liroamPaymentChannelStore,
            PaymentRoutingService liroamPaymentRoutingService,
            ObjectProvider<OrderSettlementPort> settlementPortProvider,
            AuditLog liroamAuditLog) {
        OrderSettlementPort settlementPort = attempt -> {
            OrderSettlementPort delegate = settlementPortProvider.getIfAvailable();
            if (delegate == null) {
                throw new UserFacingException("当前进程未装配订单入账端口 OrderSettlementPort");
            }
            return delegate.settlePaid(attempt);
        };
        return new PaymentCoordinator(
                liroamJdbcClient,
                new TransactionTemplate(transactionManager),
                liroamPaymentChannelRegistry,
                liroamPaymentChannelStore,
                liroamPaymentRoutingService,
                settlementPort,
                liroamAuditLog,
                JsonMapper.shared(),
                Clock.systemUTC());
    }

    @Bean
    SmartInitializingSingleton liroamPaymentChannelBootstrap(PaymentChannelStore store) {
        return store::ensureRegisteredChannels;
    }
}
