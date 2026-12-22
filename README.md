# API Explorer

A desktop client for REST APIs, made from their Swagger / OpenAPI document. It turns every endpoint into a form, and shows the answers as tables and trees instead of plain JSON.

What changed in each version is in the [changelog](CHANGELOG.md).

## Features

* **Forms instead of JSON.** The parameters and the body of each endpoint are filled in as a form, which starts from an example made from the schema.
* **Answers easy to read.** A table which opens the lists and the objects inside, a tree, the raw text and the headers, all with search.
* **Big answers.** A hundred megabytes or more are read, searched and sorted in the background.
* **Workspaces.** Several APIs with their environments, in small text files which can be kept in Git, or sent as a zip.
* **Environments and variables.** DEV, TEST and production, with `{{variables}}`, and a question before a request which may change data in production.
* **Secrets stay on the computer.** They are encrypted by Windows, and never written in the workspace.
* **OAuth 2.** The tokens are obtained and renewed by themselves, also with a login in the browser.
* **Comparison.** The same request is sent to two environments, and the differences are shown side by side.
* **Copy as cURL**, light and dark theme, proxy, and shortcuts for what is used most.

## Technology stack

* Java 25, without an application framework.
* [JavaFX 25](https://openjfx.io) with the [AtlantaFX](https://github.com/mkpaz/atlantafx) themes for the window.
* The HTTP client of Java, and Jackson for JSON and YAML. There is no database.

## Build and run

`JAVA_HOME` must be the directory of a JDK 25, without `\bin` at its end.

```bash
mvn                                  # runs from the sources
mvn package                          # tests, checkstyle and target/api-explorer.jar
mvn -Dtest=OpenApiParserTest test    # one test class
java -jar target/api-explorer.jar
```

On Windows, `api-explorer.bat` starts the jar with a double click. The path of Java is written in it. In IntelliJ IDEA, use the **API Explorer** run configuration.

The jar works on the platform it was built on (operating system and processor), because the native libraries of JavaFX are only those of that platform.

## Release

Each push to `main` is released by GitHub Actions (`.github/workflows/on-main-push.yml`), so the version in `pom.xml` is not changed by hand:

1. `1.0-SNAPSHOT` becomes `1.0`, is tested and gets the tag `api-explorer-1.0`.
2. The jar goes to the GitHub Packages of the repository. It is built on Windows, so it works only there.
3. The version for the next changes, `1.1-SNAPSHOT`, is committed to `main`. Run `git pull` before going on.

A pull request is only built and tested. What is new is written in `CHANGELOG.md` before the push.

## Use

1. **Add…**, on the left, takes the address of the document, or a file. The address of the Swagger UI page works too, when the document is at one of the usual places (such as `/v3/api-docs`). The API used last is opened again at the next start.
2. Find an endpoint with `Ctrl+K`: `get cust` finds each `GET` with `cust` in its path, tag, id or summary. `Enter` opens the first one.
3. Fill in the parameters. A field left empty is not sent. A JSON body is filled in as a form or as text, as described below.
4. Send with `Ctrl+Enter`, and search in the answer with `Ctrl+F`. `F11` hides the request, to leave the whole height to the answer.

The answer has these tabs, and those which are not needed can be turned off in **Settings**:

| Tab     | Content                                                                                                          |
|---------|------------------------------------------------------------------------------------------------------------------|
| Table   | The answer to walk through, as described below                                                                   |
| Tree    | The whole answer as a tree                                                                                       |
| Raw     | The text. `Enter` and `Shift+Enter` in the search go to the next and the previous match                          |
| Headers | The headers of the answer                                                                                        |
| Request | What was sent, as a `curl` command                                                                               |

### The body of a request

The body starts from an example made from its schema. **Form** and **JSON** show the same body, so what is written in one of them is also in the other.

* An empty field is not sent. **Clear** empties all of them, and **Example** fills them in again. What is required has a `*`, and is named above the form while it is missing.
* The objects inside open like boxes. The items of a list are added, copied and removed one by one. A list with more than 100 items is shown as JSON.
* A field takes a variable too, such as `{{customerId}}`. For a number it is sent without quotes.
* A value of the wrong type is red, but it is sent all the same, to test how the server answers.
* `null` and an empty text are written in **JSON**. The form keeps them, together with the properties which the schema does not have.
* When a schema has alternatives (`oneOf`, `anyOf`), the form has the fields of the first one. The others are written in **JSON**.

Bodies and answers are `application/json` whenever the document has it. Only an endpoint which does not, such as one which takes a file, uses the format from its document.

### The Table tab

* **On the left**, the parts of the model. A click on `orders` shows the orders of all the customers in a single table.
* **In the middle**, the records of the chosen part. A small object inside a record becomes a group of columns (**Group columns**). A list opens in its cell (`▸`) or as a table of its own (`⤢`). The columns without any value are hidden, with a link which shows them.
* **On the right**, the whole chosen record (**Details**). The arrows go to the next one.
* `Enter` or a double click opens a record, `Backspace` goes back, and the path above the table goes to any level.

When the answer has the list inside a usual wrapper, such as `content` or `items`, the table starts from the list. The page and the total are shown above it.

In a search, `Enter` and `Shift+Enter` go through the rows found. A search leaves only the rows and the branches with a match, at any depth. The columns sort by a click on their title. A right click copies a value, its JSON or its path.

### Big answers

An answer of a hundred megabytes or more can be walked through like a small one. It is read, searched, sorted and compared in the background, so the window does not freeze, and only the rows which are seen are drawn. What is different from a small answer:

* In the **Tree** tab, a list with more than 1,000 items is split into groups of 1,000.
* In the **Raw** tab, whole lines are selected (`Shift` or `Ctrl` for more), and `Ctrl+C` copies them. A line longer than 2,000 characters continues on the next one.
* When the answers of several endpoints are too big together, the oldest ones are released. The endpoint says so, and **Send** brings the answer back.

The long lists of an answer stay in the text as it was received, and a record is read only when it is needed. So an answer takes little more memory than its size, no matter which tabs are on. The **Raw** tab needs about three times the size of the answer more, but only after it is opened. The answers which are compared are read whole, and take up to ten times their size.

The largest answer accepted is a sixth of the memory of the application: about 700 MB with the `-Xmx4g` of `api-explorer.bat`.

## Workspaces

A workspace is a folder with several APIs, each with its environments. It is made of small text files, to be kept in a Git repository or in a shared folder, or sent as a zip:

```
team-apis/
├── workspace.yaml            name, version of the format
└── apis/
    └── orders/
        ├── api.yaml          name, source: the address of the document
        ├── openapi.yaml      only for a document from a file, or when a copy is kept
        └── environments/
            ├── test.yaml     name, server, production, variables, secrets
            └── production.yaml
```

```yaml
name: TEST
server: https://test.company.com/orders
production: false
variables:
  customerId: 7
secrets:
  - token
```

* **To share one**, send the folder, or use **Export to a zip…** in the menu of the workspace. The others use **Open a folder…** or **Import from a zip…**.
* **The secrets are not in it**, only their names. Do not put a password in an ordinary variable. One which was already committed to Git stays in its history, even after it is marked as secret.
* **What is in use** (the API, the environment) is remembered for each user, so it does not show up as a change in Git.
* **The files may be changed by hand or by `git pull`.** The application notices it when its window becomes active, and proposes to reload them. It never replaces a file which somebody else changed, and tells which one it is. The comments in the files are kept.
* **A file with a mistake** is named on the left, and the rest of the workspace can still be used.
* **A document is kept as it was received**, as `openapi.json` or `openapi.yaml`. All the other files are YAML.
* **Keep a copy of the document**, in the `⋯` menu of an API, is for when its server is stopped. The copy changes only with **Update the copy**.

When the address of an environment starts to point to another server, for instance after `git pull`, the application asks before it sends the secrets entered for the previous one.

The first start makes the workspace *Personal*, in the data directory, with the documents and the environments used before there were workspaces.

## Environments

**Edit…**, at the top of the window, keeps the environments of the API, such as DEV and TEST: a name, the address of the server and variables. At first there is one for each server of the document.

* `{{customerId}}` in a parameter, a header, the body, the address of the server or a credential is replaced by the variable of the chosen environment.
* **Authorize** counts only for the chosen environment.
* A variable marked as *secret* has only its name in the workspace. Each user enters the value once, on their own computer.
* For one marked as *production*, the application asks before a `POST`, `PUT`, `PATCH` or `DELETE`.

## OAuth 2

**Authorize** can obtain the token itself, wherever a bearer token is needed. The addresses are filled in from the document, when it has them:

| Way                      | When to use it                                                                                   |
|--------------------------|--------------------------------------------------------------------------------------------------|
| A token I already have   | It was obtained elsewhere                                                                        |
| Client credentials       | The application logs in as itself, with a client id and a secret                                 |
| Login in the browser     | You log in on the page of the login server (authorization code with PKCE)                        |
| User and password        | An old way, which some test servers still have                                                   |

* **The token address** may also be the one which ends with `/.well-known/openid-configuration`. The login page is then found by itself.
* **The redirect address** must be accepted by the login server for this client. At first it is `http://localhost:8765/callback`.
* The token is obtained by the first **Send**, and renewed when it expires. After an answer with the status 401, the next **Send** obtains a new one.
* The tokens are kept only in memory. The client id and the secrets are kept like the others, encrypted and never in the workspace.
* The client, the user, the password and the scopes may have variables, such as `{{clientSecret}}`. The addresses may not, because the variables come from the workspace, and somebody else could send the secrets to another server.
* A header `Authorization` written by hand wins, and then no token is asked for.

## Comparing two environments

**Compare with** sends the same request to the chosen environment and to another one, and shows the two answers side by side, coloured by what is different. For a request which may change data it always asks first, because it changes both.

* The items of a list are matched by an identifier which both lists have in common (`id`, `uuid`, `code`, `name` and others). Without one, a new item does not make those after it look changed. **Match lists by** chooses another property, or the position.
* **Ignore fields** leaves out properties such as `timestamp`, at any depth. A right click on a row adds its field. The list is saved, and counts for all the APIs.
* The order of the properties does not count. Only the statuses and the bodies are compared, not the headers.

## Settings

**Settings**, at the bottom left, opens the page with the settings. **OK** applies them at once, also to the answers which are open, and saves them in `settings.yaml`:

| Section        | Key                                                          | What it does                                                            |
|----------------|--------------------------------------------------------------|-------------------------------------------------------------------------|
| `views`      | `table`, `tree`, `raw`, `headers`, `request`                 | The tabs of an answer. One which is not JSON is always shown as text    |
| `table`      | `model-outline`, `details`, `group-columns`, `hide-empty-columns` | How the table starts. Its buttons still change it for a single answer |
| `request`    | `body-as-form`                                               | Whether a body is first shown as a form. It counts for the endpoints opened afterwards |
| `memory`     | `keep-responses`                                             | When it is `false`, only the last answer stays in memory                |
| `appearance` | `theme`, `response-on-the-right`                             | `LIGHT` or `DARK`, and where the answer is                              |
| `documents`  | `open-last`                                                  | Whether the API used last is opened at start                              |
| `network`    | `proxy`, `trust-all-certificates`                            | How the servers are reached                                             |
| `comparison` | `ignored-fields`                                             | The properties left out of a comparison, separated by commas            |

The file can also be changed by hand, and its comments are kept. The changes count from the next answer, and the theme from the next start. While there is a mistake in it, the default settings are used, and the **Settings** page tells which line is wrong.

```yaml
views:
  table: true
  raw: false
comparison:
  ignored-fields: timestamp, traceId
```

The settings of an older version are taken over from `settings.ini` at the first start. That file is not used afterwards, so it can be deleted.

## Good to know

* **Authorize** takes a bearer token, a user with a password, or an API key, as the document says. It can also obtain OAuth 2 tokens, as described in [OAuth 2](#oauth-2).
* A redirect is shown as it is, not followed.
* Swagger 2.0 and OpenAPI 3.0 and 3.1 are supported. References to other files (`$ref: other.yaml#/...`) are not followed.
* *Trust all certificates*, in **Settings**, is for test servers with their own certificates. It turns off the checks of HTTPS for every server, so leave it off otherwise.

## Data

These are in `.apiexplorer`, in the home directory of the user:

| File                    | Content                                                                                                     |
|-------------------------|-------------------------------------------------------------------------------------------------------------|
| `settings.yaml`         | The settings                                                                                                |
| `workspaces.yaml`       | The list of the workspaces, and what was used last in each of them                                          |
| `workspaces/personal`   | The first workspace                                                                                         |
| `secrets.yaml`          | The secrets and what was entered in **Authorize**, encrypted by Windows for this user on this computer. On other systems they are kept only in memory |
| `application.log`       | The log                                                                                                     |

The secrets belong to the path of the workspace, so they must be entered again after its folder is moved. To use another directory, add `--apiexplorer.data-directory=D:/data` at the end of the command.

## Structure

The class `Components` creates the services and the views, and gives each of them what it needs.

| Package   | Content                                                                          |
|-----------|----------------------------------------------------------------------------------|
| `openapi` | Reads the documents, and makes examples from their schemas                       |
| `http`    | Builds and sends the requests                                                    |
| `json`    | What the views need to know about an answer: columns, order, search, differences |
| `form`    | The form of a JSON body, without its window                                      |
| `service`, `storage`, `domain` | The workspaces, the settings, the secrets and their files   |
| `view`    | The window. The views are created on the thread of JavaFX                        |
