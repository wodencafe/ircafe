@ApplicationModule(
    displayName = "Notifications",
    allowedDependencies = {
      "config::execution",
      "config::properties",
      "config::api",
      "model",
      "util"
    })
package cafe.woden.ircclient.notify;

import org.springframework.modulith.ApplicationModule;
