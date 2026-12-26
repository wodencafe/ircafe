@ApplicationModule(
    displayName = "IRC Transport",
    allowedDependencies = {
      "bouncer::api",
      "bouncer::backend",
      "bouncer::spi",
      "config",
      "config::execution",
      "config::properties",
      "config::api",
      "net",
      "state::api",
      "util"
    })
package cafe.woden.ircclient.irc;

import org.springframework.modulith.ApplicationModule;
