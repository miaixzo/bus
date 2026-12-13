/*
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
 ~                                                                           ~
 ~ Copyright (c) 2015-2026 miaixz.org and other contributors.                ~
 ~                                                                           ~
 ~ Licensed under the Apache License, Version 2.0 (the "License");           ~
 ~ you may not use this file except in compliance with the License.          ~
 ~ You may obtain a copy of the License at                                   ~
 ~                                                                           ~
 ~      https://www.apache.org/licenses/LICENSE-2.0                          ~
 ~                                                                           ~
 ~ Unless required by applicable law or agreed to in writing, software       ~
 ~ distributed under the License is distributed on an "AS IS" BASIS,         ~
 ~ WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  ~
 ~ See the License for the specific language governing permissions and       ~
 ~ limitations under the License.                                            ~
 ~                                                                           ~
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
*/
package org.miaixz.bus.starter.jdbc;

import java.util.*;

import javax.sql.DataSource;

import org.springframework.aop.config.AopConfigUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.interceptor.BeanFactoryTransactionAttributeSourceAdvisor;

import com.zaxxer.hikari.HikariDataSource;

import org.miaixz.bus.spring.bean.EnvironmentResolver;
import org.miaixz.bus.spring.boot.condition.ConditionalOnEnabled;
import org.miaixz.bus.spring.jdbc.*;
import org.miaixz.bus.starter.GeniusBuilder;
import org.miaixz.bus.starter.GeniusStarter;
import org.miaixz.bus.starter.annotation.EnableJdbc;

/**
 * Assembles dynamic JDBC routing, annotation advice, and transaction management Beans.
 * <p>
 * Configuration parsing belongs to {@link DataSourceResolver}; concrete pool creation belongs to
 * {@link DataSourceFactory}. This class only connects those collaborators to Spring Bean lifecycle infrastructure.
 *
 * @author Kimi Liu
 */
@ConditionalOnClass(value = { HikariDataSource.class })
@ConditionalOnEnabled(annotation = EnableJdbc.class, prefix = GeniusBuilder.DATASOURCE, matchIfMissing = true)
@Configuration(proxyBeanMethods = false)
@ImportAutoConfiguration(GeniusStarter.Bindings.class)
@Import(JdbcConfiguration.ProxyRegistrar.class)
@AutoConfigureBefore(value = { DataSourceAutoConfiguration.class })
public class JdbcConfiguration {

    /**
     * Defines the ordered datasource prefixes and default pool implementation.
     */
    private final JdbcDescriptor descriptor = JdbcDescriptor.defaults();

    /**
     * Creates concrete datasource instances from the selected mapping.
     */
    private final DataSourceFactory dataSourceFactory = new DataSourceFactory(descriptor.getDefaultType());

    /**
     * Releases datasource instances created before JDBC assembly failed.
     *
     * @param sources partially created datasource mapping
     */
    private static void close(Map<Object, Object> sources) {
        Set<Object> released = Collections.newSetFromMap(new IdentityHashMap<>());
        RuntimeException failure = null;
        for (Object source : sources.values()) {
            if (!released.add(source) || !(source instanceof AutoCloseable closeable)) {
                continue;
            }
            try {
                closeable.close();
            } catch (RuntimeException exception) {
                if (failure == null) {
                    failure = exception;
                } else {
                    failure.addSuppressed(exception);
                }
            } catch (Exception exception) {
                RuntimeException wrapped = new IllegalStateException(
                        "Failed to close datasource after JDBC assembly failure", exception);
                if (failure == null) {
                    failure = wrapped;
                } else {
                    failure.addSuppressed(wrapped);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Creates dynamic datasource routing advice after the routing datasource is present.
     *
     * @param dataSourceHolder application-context-scoped routing state
     * @return dynamic datasource aspect
     */
    @Bean
    @ConditionalOnMissingBean(AspectjJdbcProxy.class)
    public AspectjJdbcProxy aspectjJdbcProxy(DataSourceHolder dataSourceHolder) {
        return new AspectjJdbcProxy(dataSourceHolder);
    }

    /**
     * Creates the application-context-scoped datasource routing state.
     *
     * @return datasource routing state
     */
    @Bean
    @ConditionalOnMissingBean(DataSourceHolder.class)
    public DataSourceHolder dataSourceHolder() {
        return new DataSourceHolder();
    }

    /**
     * Binds the first configured datasource root when the default routing datasource is requested.
     *
     * @param bindings application property and snapshot resolver
     * @return validated primary and additional datasource definitions
     */
    @Bean
    @Lazy
    @ConditionalOnMissingBean({ DataSource.class, DataSourceMapping.class })
    DataSourceMapping dataSourceMapping(EnvironmentResolver bindings) {
        return new DataSourceResolver(bindings, descriptor.getPrefixes()).resolve();
    }

    /**
     * Creates the primary routing datasource from one fully resolved configuration mapping.
     * <p>
     * JDBC owns the application primary key and thread-local route. Optional integrations observe successful route
     * changes through {@link DataSourceListener} without becoming dependencies of JDBC assembly.
     *
     * @param mapping          validated datasource definitions
     * @param dataSourceHolder datasource routing state
     * @param listeners        ordered observers of datasource route changes
     * @return configured dynamic datasource
     */
    @Bean(destroyMethod = "close")
    @Primary
    @ConditionalOnMissingBean(DataSource.class)
    public DynamicDataSource dataSource(
            DataSourceMapping mapping,
            DataSourceHolder dataSourceHolder,
            ObjectProvider<DataSourceListener> listeners) {
        dataSourceHolder.remove();
        try {
            dataSourceHolder.setDefaultKey(mapping.getPrimary());

            Map<Object, Object> sources = new LinkedHashMap<>();
            try {
                mapping.getSources().forEach((name, definition) -> {
                    DataSource source = this.dataSourceFactory.create(definition);
                    sources.put(name, source);
                });
            } catch (RuntimeException | Error exception) {
                try {
                    close(sources);
                } catch (RuntimeException closeException) {
                    exception.addSuppressed(closeException);
                }
                throw exception;
            }

            DynamicDataSource dataSource = new DynamicDataSource(dataSourceHolder, listeners.orderedStream().toList());
            dataSource.setPrimary(mapping.getPrimary());
            dataSource.setTargetDataSources(sources);
            return dataSource;
        } finally {
            // Bean initialization must never leave a routing key on the bootstrap thread.
            dataSourceHolder.remove();
        }
    }

    /**
     * Creates the transaction manager for the effective routing datasource.
     *
     * @param dataSource effective application datasource
     * @return datasource transaction manager
     */
    @Bean
    @ConditionalOnMissingBean(type = "org.springframework.transaction.PlatformTransactionManager")
    public DataSourceTransactionManager transactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    /**
     * Creates immutable Bus transaction operations backed by the existing transaction manager.
     *
     * @param manager effective application transaction manager
     * @return framework transaction operations
     */
    @Bean
    @ConditionalOnMissingBean(Transactions.class)
    public Transactions transactions(PlatformTransactionManager manager) {
        return new Transactions(manager);
    }

    /**
     * Resolves method, class, inherited, and composed Bus transaction declarations.
     *
     * @return Bus transaction attribute source
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public TransactionAnnotationSource busTransactionAttributeSource() {
        return new TransactionAnnotationSource();
    }

    /**
     * Applies Bus transaction attributes and translates infrastructure failures at the transaction boundary.
     *
     * @param source framework transaction declarations
     * @return transaction advice using the existing manager selection rules
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public JdbcTransactionInterceptor busTransactionInterceptor(TransactionAnnotationSource source) {
        var interceptor = new JdbcTransactionInterceptor();
        interceptor.setTransactionAttributeSource(source);
        return interceptor;
    }

    /**
     * Registers transaction advice only for methods covered by Bus transaction declarations.
     *
     * @param source framework transaction declarations
     * @return framework transaction advisor
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public BeanFactoryTransactionAttributeSourceAdvisor busTransactionAdvisor(TransactionAnnotationSource source) {
        var advisor = new BeanFactoryTransactionAttributeSourceAdvisor();
        advisor.setTransactionAttributeSource(source);
        advisor.setAdviceBeanName("busTransactionInterceptor");
        return advisor;
    }

    /**
     * Discovers Core commit listeners and registers their Spring transaction adapters and AOT hints.
     *
     * @return commit listener registration infrastructure
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    @ConditionalOnMissingBean(AfterCommitListenerProcessor.class)
    public static AfterCommitListenerProcessor busAfterCommitListenerProcessor() {
        return new AfterCommitListenerProcessor();
    }

    /**
     * Registers the standard proxy infrastructure while preserving the host's proxy preference.
     *
     * @author Kimi Liu
     */
    static class ProxyRegistrar implements ImportBeanDefinitionRegistrar {

        /**
         * Installs the infrastructure advisor proxy creator if the context does not already have one.
         *
         * @param metadata importing JDBC configuration metadata
         * @param registry current bean definition registry
         */
        @Override
        public void registerBeanDefinitions(
                org.springframework.core.type.AnnotationMetadata metadata,
                BeanDefinitionRegistry registry) {
            AopConfigUtils.registerAutoProxyCreatorIfNecessary(registry);
        }

    }

}
