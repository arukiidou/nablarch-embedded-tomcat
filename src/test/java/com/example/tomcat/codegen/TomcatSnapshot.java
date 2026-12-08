package com.example.tomcat.codegen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;

import org.apache.catalina.Container;
import org.apache.catalina.Context;
import org.apache.catalina.Engine;
import org.apache.catalina.Host;
import org.apache.catalina.LifecycleListener;
import org.apache.catalina.Server;
import org.apache.catalina.Service;
import org.apache.catalina.Valve;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.valves.AccessLogValve;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;

/** 2つの Tomcat 構成を比べるため、設定値を順序付きの文字列一覧にする。 */
public final class TomcatSnapshot {

    private TomcatSnapshot() {
    }

    public static List<String> of(Server server) {
        List<String> out = new ArrayList<>();
        out.add("Server.port=" + server.getPort());
        out.add("Server.shutdown=" + server.getShutdown());
        out.add("Server.portOffset=" + server.getPortOffset());
        out.add("Server.listeners=" + classNames(server.findLifecycleListeners()));
        out.add("Server.globalNamingResources=" + (server.getGlobalNamingResources() != null));
        for (Service service : server.findServices()) {
            out.add("Service.name=" + service.getName());
            for (Connector c : service.findConnectors()) {
                out.add("Connector.port=" + c.getPort());
                out.add("Connector.protocolHandler=" + c.getProtocolHandlerClassName());
                out.add("Connector.redirectPort=" + c.getRedirectPort());
                out.add("Connector.connectionTimeout=" + c.getProperty("connectionTimeout"));
                out.add("Connector.portOffset=" + c.getPortOffset());
            }
            Engine engine = (Engine) service.getContainer();
            out.add("Engine.name=" + engine.getName());
            out.add("Engine.defaultHost=" + engine.getDefaultHost());
            out.add("Engine.listeners=" + classNames(engine.findLifecycleListeners()));
            for (Container child : engine.findChildren()) {
                Host host = (Host) child;
                out.add("Host.name=" + host.getName());
                out.add("Host.appBase=" + host.getAppBase());
                out.add("Host.unpackWARs=" + ((org.apache.catalina.core.StandardHost) host).isUnpackWARs());
                out.add("Host.autoDeploy=" + host.getAutoDeploy());
                out.add("Host.listeners=" + classNames(host.findLifecycleListeners()));
                for (Valve valve : host.getPipeline().getValves()) {
                    out.add("Valve=" + valve.getClass().getName());
                    if (valve instanceof AccessLogValve v) {
                        out.add("AccessLogValve.directory=" + v.getDirectory());
                        out.add("AccessLogValve.prefix=" + v.getPrefix());
                        out.add("AccessLogValve.rotatable=" + v.isRotatable());
                        out.add("AccessLogValve.pattern=" + v.getPattern());
                    }
                }
            }
        }
        return out;
    }

    /** web.xml 由来の Context 設定（起動後に比較する）。 */
    public static List<String> of(Context context) {
        List<String> out = new ArrayList<>();
        out.add("displayName=" + context.getDisplayName());
        TreeMap<String, String> params = new TreeMap<>();
        for (String name : Collections.list(context.getServletContext().getInitParameterNames())) {
            params.put(name, context.getServletContext().getInitParameter(name));
        }
        out.add("contextParams=" + params);
        out.add("listeners=" + Arrays.stream(context.getApplicationLifecycleListeners())
                .map(l -> l.getClass().getName()).toList());
        for (FilterDef def : context.findFilterDefs()) {
            out.add("filter=" + def.getFilterName() + " class=" + def.getFilterClass() + " params="
                    + new TreeMap<>(def.getParameterMap()) + " async=" + def.getAsyncSupportedBoolean());
        }
        for (FilterMap map : context.findFilterMaps()) {
            out.add("filterMap=" + map.getFilterName() + " urls=" + Arrays.toString(map.getURLPatterns())
                    + " servlets=" + Arrays.toString(map.getServletNames()) + " dispatcher="
                    + map.getDispatcherMapping());
        }
        return out;
    }

    private static List<String> classNames(LifecycleListener[] listeners) {
        return Arrays.stream(listeners).map(l -> l.getClass().getName()).toList();
    }
}
