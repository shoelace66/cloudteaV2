package com.cloudtea.database;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import java.sql.DriverManager;
import java.util.UUID;

/** Isolates each legacy suite in a fresh schema on an explicitly supplied test server, or uses Docker. */
public final class TestPostgres implements AutoCloseable {
    private final PostgreSQLContainer<?> container;
    private final String jdbcUrl,username,password;
    public TestPostgres(){
        String supplied=System.getProperty("cloudtea.test.jdbc-url","");
        if(supplied.isBlank()){
            container=new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:0.8.1-pg17").asCompatibleSubstituteFor("postgres"));
            container.start();jdbcUrl=container.getJdbcUrl();username=container.getUsername();password=container.getPassword();
        }else{
            container=null;username=System.getProperty("cloudtea.test.jdbc-username","cloudtea");password=System.getProperty("cloudtea.test.jdbc-password","");
            String schema="cloudtea_verify_"+UUID.randomUUID().toString().replace("-","");
            try(var c=DriverManager.getConnection(supplied,username,password);var s=c.createStatement()){
                s.execute("CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public");
                s.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA public");
                s.execute("CREATE SCHEMA "+schema);
            }catch(Exception e){throw new IllegalStateException("Cannot prepare isolated verification schema",e);}
            jdbcUrl=supplied+(supplied.contains("?")?"&":"?")+"currentSchema="+schema+",public";
            // Keep the small test schema for inspection. No destructive cleanup against supplied servers.
        }
    }
    public String getJdbcUrl(){return jdbcUrl;}
    public String getUsername(){return username;}
    public String getPassword(){return password;}
    public void close(){if(container!=null)container.stop();}
}
