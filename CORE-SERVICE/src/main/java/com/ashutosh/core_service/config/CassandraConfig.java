package com.ashutosh.core_service.config;

import com.datastax.oss.driver.api.core.config.DefaultDriverOption;
import com.datastax.oss.driver.api.core.config.DriverConfigLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.cassandra.config.AbstractCassandraConfiguration;
import org.springframework.data.cassandra.config.SchemaAction;
import org.springframework.data.cassandra.config.SessionBuilderConfigurer;
import org.springframework.data.cassandra.core.cql.keyspace.CreateKeyspaceSpecification;
import org.springframework.data.cassandra.core.cql.keyspace.KeyspaceOption;
import org.springframework.data.cassandra.repository.config.EnableCassandraRepositories;

import java.time.Duration;
import java.util.Collections;
import java.util.List;

@Configuration
@ConditionalOnProperty(name = "spring.cassandra.enabled", havingValue = "true", matchIfMissing = true)
@EnableCassandraRepositories(basePackages = "com.ashutosh.core_service.repository.cassandra")
public class CassandraConfig extends AbstractCassandraConfiguration {

    @Value("${spring.cassandra.keyspace-name:chat_core}")
    private String keyspaceName;

    @Value("${spring.cassandra.contact-points:localhost}")
    private String contactPoints;

    @Value("${spring.cassandra.port:9042}")
    private int port;

    @Value("${spring.cassandra.local-datacenter:datacenter1}")
    private String localDatacenter;

    // Empty by default for local Cassandra with authentication disabled.
    @Value("${spring.cassandra.username:}")
    private String username;

    @Value("${spring.cassandra.password:}")
    private String password;

    @Value("${spring.cassandra.request.timeout:3s}")
    private Duration requestTimeout;

    @Value("${spring.cassandra.connection.connect-timeout:3s}")
    private Duration connectTimeout;

    @Value("${cassandra.replication-factor:${CASSANDRA_REPLICATION_FACTOR:1}}")
    private int replicationFactor;

    @Override
    protected String getKeyspaceName() {
        return keyspaceName;
    }

    @Override
    protected String getContactPoints() {
        return contactPoints;
    }

    @Override
    protected int getPort() {
        return port;
    }

    @Override
    protected String getLocalDataCenter() {
        return localDatacenter;
    }

    @Override
    protected SessionBuilderConfigurer getSessionBuilderConfigurer() {
        return builder -> {
            DriverConfigLoader configLoader = DriverConfigLoader.programmaticBuilder()
                    .withDuration(DefaultDriverOption.REQUEST_TIMEOUT, requestTimeout)
                    .withDuration(DefaultDriverOption.CONNECTION_CONNECT_TIMEOUT, connectTimeout)
                    .build();
            builder.withConfigLoader(configLoader);
            if (username != null && !username.isBlank()) {
                builder.withAuthCredentials(username, password);
            }
            return builder;
        };
    }

    @Override
    public SchemaAction getSchemaAction() {
        return SchemaAction.CREATE_IF_NOT_EXISTS;
    }

    @Override
    protected List<CreateKeyspaceSpecification> getKeyspaceCreations() {
        return Collections.singletonList(
                CreateKeyspaceSpecification.createKeyspace(keyspaceName)
                        .ifNotExists()
                        .with(KeyspaceOption.DURABLE_WRITES, true)
                        .withSimpleReplication(Math.max(1, replicationFactor))
        );
    }

    @Override
    public String[] getEntityBasePackages() {
        return new String[]{"com.ashutosh.core_service.entity.cassandra"};
    }
}
