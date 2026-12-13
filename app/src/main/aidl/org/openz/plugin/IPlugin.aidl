package org.openz.plugin;

import org.openz.plugin.IPluginHost;

/**
 * Entry point of an OpenZ plugin. The plugin app exports a service with the intent filter
 * `org.openz.plugin.BIND`; OpenZ binds it and talks to this interface.
 *
 * Copies of this file and IPluginHost.aidl live in the OpenZ-Api repository, which is the
 * authoritative documentation for plugin authors.
 */
interface IPlugin {

    /** Plugin API version the plugin was built against. */
    int apiVersion() = 1;

    /** Display name shown in OpenZ. */
    String pluginName() = 2;

    /** One-line description shown in OpenZ. */
    String pluginDescription() = 3;

    /** Commands as "id\tlabel" pairs. */
    String[] commands() = 4;

    /** Called once after binding. [host] exposes the OpenZ services to the plugin. */
    void onLoad(IPluginHost host) = 5;

    /** Called when the user runs [commandId] on [path] (a file or a folder). */
    void onCommand(String commandId, String path) = 6;

    /** Called before OpenZ unbinds the service. */
    void destroy() = 7;
}
