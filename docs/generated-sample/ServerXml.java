// Generated from server.xml by Tomcat's Catalina -generateCode. Do not edit.
package com.example.generated.tomcat;
public class ServerXml implements org.apache.catalina.startup.Catalina.ServerXml {
public void load(org.apache.catalina.startup.Catalina tc_GeneratingCatalina_0) throws Exception {


org.apache.catalina.core.StandardServer tc_StandardServer_1 = new org.apache.catalina.core.StandardServer();
tc_StandardServer_1.setPort(Integer.parseInt("8005"));
tc_StandardServer_1.setShutdown("SHUTDOWN");


org.apache.catalina.startup.VersionLoggerListener tc_VersionLoggerListener_2 = new org.apache.catalina.startup.VersionLoggerListener();
tc_StandardServer_1.addLifecycleListener(tc_VersionLoggerListener_2);


org.apache.catalina.core.AprLifecycleListener tc_AprLifecycleListener_3 = new org.apache.catalina.core.AprLifecycleListener();
tc_AprLifecycleListener_3.setSSLEngine("on");
tc_StandardServer_1.addLifecycleListener(tc_AprLifecycleListener_3);


org.apache.catalina.core.JreMemoryLeakPreventionListener tc_JreMemoryLeakPreventionListener_4 = new org.apache.catalina.core.JreMemoryLeakPreventionListener();
tc_StandardServer_1.addLifecycleListener(tc_JreMemoryLeakPreventionListener_4);


org.apache.catalina.mbeans.GlobalResourcesLifecycleListener tc_GlobalResourcesLifecycleListener_5 = new org.apache.catalina.mbeans.GlobalResourcesLifecycleListener();
tc_StandardServer_1.addLifecycleListener(tc_GlobalResourcesLifecycleListener_5);


org.apache.catalina.core.ThreadLocalLeakPreventionListener tc_ThreadLocalLeakPreventionListener_6 = new org.apache.catalina.core.ThreadLocalLeakPreventionListener();
tc_StandardServer_1.addLifecycleListener(tc_ThreadLocalLeakPreventionListener_6);


org.apache.catalina.deploy.NamingResourcesImpl tc_NamingResourcesImpl_7 = new org.apache.catalina.deploy.NamingResourcesImpl();
tc_StandardServer_1.setGlobalNamingResources(tc_NamingResourcesImpl_7);


org.apache.catalina.core.StandardService tc_StandardService_8 = new org.apache.catalina.core.StandardService();
tc_StandardService_8.setName("Catalina");

org.apache.catalina.connector.Connector tc_Connector_9 = new org.apache.catalina.connector.Connector(new org.apache.coyote.http11.Http11NioProtocol());
tc_Connector_9.setPort(Integer.parseInt("8080"));
tc_Connector_9.setProperty("connectionTimeout", "20000");
tc_Connector_9.setRedirectPort(Integer.parseInt("8443"));
tc_Connector_9.setPortOffset(tc_StandardServer_1.getPortOffset());
tc_StandardService_8.addConnector(tc_Connector_9);


org.apache.catalina.core.StandardEngine tc_StandardEngine_10 = new org.apache.catalina.core.StandardEngine();
tc_StandardEngine_10.setName("Catalina");
tc_StandardEngine_10.setDefaultHost("localhost");
tc_StandardEngine_10.addLifecycleListener(new org.apache.catalina.startup.EngineConfig());
tc_StandardEngine_10.setParentClassLoader(tc_GeneratingCatalina_0.getParentClassLoader());


org.apache.catalina.core.StandardHost tc_StandardHost_11 = new org.apache.catalina.core.StandardHost();
tc_StandardHost_11.setName("localhost");
tc_StandardHost_11.setAppBase("webapps");
tc_StandardHost_11.setUnpackWARs(Boolean.parseBoolean("false"));
tc_StandardHost_11.setAutoDeploy(Boolean.parseBoolean("false"));
tc_StandardHost_11.setParentClassLoader(tc_StandardEngine_10.getParentClassLoader());
tc_StandardHost_11.addLifecycleListener(new org.apache.catalina.startup.HostConfig());


org.apache.catalina.valves.AccessLogValve tc_AccessLogValve_12 = new org.apache.catalina.valves.AccessLogValve();
tc_AccessLogValve_12.setDirectory("/proc/self/fd");
tc_AccessLogValve_12.setPrefix("1");
tc_AccessLogValve_12.setRotatable(Boolean.parseBoolean("false"));
tc_AccessLogValve_12.setPattern("%h %l %u %t \"%r\" %s %b");
tc_StandardHost_11.addValve(tc_AccessLogValve_12);
tc_StandardEngine_10.addChild(tc_StandardHost_11);
tc_StandardService_8.setContainer(tc_StandardEngine_10);
tc_StandardServer_1.addService(tc_StandardService_8);
tc_GeneratingCatalina_0.setServer(tc_StandardServer_1);
}
}
