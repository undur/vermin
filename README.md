## 🐀 vermin

Builds Maven projects from git, at the press of a button. The builder in the stack: vermilingua packages,
JavaMonitor and wotaskd deploy and run, modulo serves.

* **vermin-core** is the engine. Plain Java, no web framework, to be hosted by some application.
* **vermin-app** is an ng-objects application hosting it.

Deploying isn't implemented yet. The goals are `install` and `package`.

## Running

Run `vermin.app.Application` and open [localhost:1200](http://localhost:1200/). Everything is kept in `~/.vermin`
(change it with `-Dvermin.home=…`):

| | |
| --- | --- |
| `vermin.toml` | Settings, optional |
| `projects/` | A TOML file for each project |
| `builds/` | The history of builds, with logs |
| `workspaces/` | Checked out sources |
| `repository/` | vermin's own local Maven repository |

```toml
# vermin.toml. All optional
maven = "/opt/homebrew/bin/mvn"
sharedRepository = "/Users/me/.m2/repository"

[[jdks]]
name = "JDK 27"
home = "/opt/jdk-27"
```

Builds install into vermin's own repository. `sharedRepository` (by default `~/.m2/repository`) is only read from,
so a build never replaces a snapshot you've installed yourself. This uses `maven.repo.local.tail`, so it needs
Maven 3.9 or later.

## Security

**There's no login.** Anyone who can use vermin can run anything as the user it runs as, so it only answers requests
from the machine it's on. Don't put it behind a proxy, which would make every request look local, until it has
authentication.
