package com.liroam.catalog.config;

import java.util.Set;

import javax.sql.DataSource;

import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.catalog.SkuBindings;
import com.liroam.catalog.SupplierAdapterRegistry;
import com.liroam.catalog.SupplierAdmin;
import com.liroam.catalog.SupplierDirectory;
import com.liroam.catalog.SupplierWiringCheck;
import com.liroam.catalog.web.ManagerSupplierController;
import com.liroam.common.audit.AuditLog;
import com.liroam.common.safety.Simulated;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.WebSurface;
import com.liroam.schema.LiroamSchemaAutoConfiguration;
import com.liroam.supplier.spi.SupplierAdapter;

@AutoConfiguration(after = LiroamSchemaAutoConfiguration.class)
public class LiroamCatalogAutoConfiguration {

    /** 模拟供应商只在这两个 profile 装配（liroam-supplier-mock），后台也只在这时允许把供应商切过去。 */
    private static final Profiles SIMULATED_SELECTABLE = Profiles.of("dev", "test");

    /** 自有模块共用；名字带前缀，避免与壳或 Boot 自带的 JdbcClient 冲突。 */
    @Bean
    JdbcClient liroamJdbcClient(DataSource dataSource) {
        return JdbcClient.create(dataSource);
    }

    @Bean
    AuditLog liroamAuditLog(JdbcClient liroamJdbcClient) {
        return new AuditLog(liroamJdbcClient);
    }

    @Bean
    Settings liroamSettings(JdbcClient liroamJdbcClient, AuditLog liroamAuditLog) {
        return new Settings(liroamJdbcClient, liroamAuditLog);
    }

    @Bean
    SkuBindings liroamSkuBindings(JdbcClient liroamJdbcClient) {
        return new SkuBindings(liroamJdbcClient);
    }

    @Bean
    SupplierDirectory liroamSupplierDirectory(JdbcClient liroamJdbcClient) {
        return new SupplierDirectory(liroamJdbcClient);
    }

    /** 允许一个适配器都没有（P1 尚未接入供应商）。模拟实现按 {@link Simulated} 认定，与生产闸同一口径。 */
    @Bean
    SupplierAdapterRegistry liroamSupplierAdapterRegistry(ListableBeanFactory beans, Environment env) {
        return new SupplierAdapterRegistry(beans.getBeansOfType(SupplierAdapter.class), Set.of(beans.getBeanNamesForAnnotation(Simulated.class)),
                env.acceptsProfiles(SIMULATED_SELECTABLE));
    }

    /** 在全部单例（含自有迁移）就绪后核对，此时 lr_supplier 已存在。 */
    @Bean
    SupplierWiringCheck liroamSupplierWiringCheck(SupplierDirectory liroamSupplierDirectory, SupplierAdapterRegistry liroamSupplierAdapterRegistry) {
        return new SupplierWiringCheck(liroamSupplierDirectory, liroamSupplierAdapterRegistry);
    }

    @Bean
    SupplierAdmin liroamSupplierAdmin(JdbcClient liroamJdbcClient, SupplierAdapterRegistry liroamSupplierAdapterRegistry, AuditLog liroamAuditLog) {
        return new SupplierAdmin(liroamJdbcClient, liroamSupplierAdapterRegistry, liroamAuditLog);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnProperty(name = WebSurface.PROPERTY, havingValue = WebSurface.MANAGER)
    static class ManagerWeb {

        @Bean
        ManagerSupplierController liroamManagerSupplierController(CurrentActor actor, SupplierAdmin liroamSupplierAdmin) {
            return new ManagerSupplierController(actor, liroamSupplierAdmin);
        }
    }
}
