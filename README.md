# API Explorer

A desktop client for REST APIs, made from their Swagger / OpenAPI document. It turns every endpoint into a form, and shows the answers as tables and trees instead of plain JSON.

![The answer of an endpoint as a table, with the endpoints on the left and the chosen record on the right](docs/images/table.png)

What changed in each version is in the [changelog](CHANGELOG.md).

## Features

* **Forms instead of JSON.** The parameters and the body of each endpoint are filled in as a form, which starts from an example made from the schema.
* **Saved values.** What is filled in for a test client is kept under a name, and filled in again with a click.
* **Tabs, also side by side.** Several endpoints are open at once, and two answers can be seen next to each other.
* **Everything from the keyboard.** `Ctrl+Shift+P` finds what to do by name: switch the environment, export, open an endpoint or the settings.
* **Favorites and recent.** The endpoints used most are at the top of the list.
* **Answers easy to read.** A table which opens the lists and the objects inside, a tree, the raw text and the headers, all with search.
* **JSONPath, filters and summaries.** What matters in a long answer is found with an expression, with conditions on the columns, or from the summary of a column.
* **Big answers.** A hundred megabytes or more are read, searched and sorted in the background.
* **Workspaces.** Several APIs with their environments, in small text files which can be kept in Git, or sent as a zip.
* **Environments and variables.** DEV, TEST and production, with `{{variables}}`, and a question before a request which may change data in production.
* **Secrets stay on the computer.** They are encrypted by Windows, and never written in the workspace.
* **OAuth 2.** The tokens are obtained and renewed by themselves, also with a login in the browser.
* **Comparison.** The same request is sent to two environments, and the differences are shown side by side.
* **Copy as cURL**, light and dark theme, and proxy.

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

Everything else can be done from the keyboard too, with the [commands](#commands).

The answer has these tabs, and those which are not needed can be turned off in **Settings**:

| Tab     | Content                                                                                                          |
|---------|------------------------------------------------------------------------------------------------------------------|
| Table   | The answer to walk through, as described below                                                                   |
| Tree    | The whole answer as a tree                                                                                       |
| Raw     | The text. `Enter` and `Shift+Enter` in the search go to the next and the previous match                          |
| Headers | The headers of the answer                                                                                        |
| Request | What was sent, as a `curl` command                                                                               |

### Several endpoints at once

Each endpoint opens in a tab, which has in its title the path and the query it was sent with. A click on an endpoint which is already open goes to its tab. One which was only looked at, without anything filled in or sent, leaves its place to the next one, so the tabs do not pile up.

![The failed orders and the paid ones, side by side](docs/images/tabs.png)

* **Side by side.** A right click on a tab has **Duplicate the tab side by side**, to send the same request with other values and see both answers. It also moves a tab to the other side. A right click on an endpoint in the list has **Open side by side**. What is chosen in the list opens on the side in use, which has the coloured line under its tab.
* **More tabs for the same endpoint.** `Ctrl` and a click in the list, a click with the middle button, or **Duplicate the tab**, which keeps what is filled in.
* A closed tab comes back with `Ctrl+Shift+T`, or when its endpoint is opened again, with what was filled in, but without the answer. The last 10 are kept.
* Each API has its own tabs. The environment is the same for all of them, and each answer says which one it came from. The tabs are not kept after the application is closed, nor after the document is loaded again.
* Side by side, on a small screen, the table has the whole width. **Details** still shows the chosen record.

### Commands

`Ctrl+Shift+P`, or **Commands** at the bottom left, opens a list with what can be done now. A few letters of some words are enough: `sw test` finds **Switch to TEST**, and `exp tab` finds **Export the table…**. It finds the endpoints too, by the same words as the search. The arrows choose, `Enter` does it, and `Esc` closes the list.

![The commands, over the window](docs/images/commands.png)

These also have their own keys:

| Keys                                   | What they do                                               |
|----------------------------------------|------------------------------------------------------------|
| `Ctrl+Shift+P`                         | Opens the commands                                         |
| `Ctrl+K`                               | Searches the endpoints                                     |
| `Ctrl+Enter`                           | Sends the request                                          |
| `Ctrl+F`                               | Searches in the answer                                     |
| `F11`                                  | Hides the request, or shows it again                       |
| `Ctrl+Tab`, `Ctrl+Shift+Tab`           | Go to the next and to the previous tab                     |
| `F6`                                   | Goes to the other side                                     |
| `Ctrl+W`, `Ctrl+Shift+T`               | Close the tab, and bring back the last one closed          |

On a Mac, `Cmd` takes the place of `Ctrl`, except for `Ctrl+Tab`.

### Favorites and recent

The star next to the path of an endpoint, or a right click on it in the list, makes it a favorite. The favorites are at the top of the list, and under them are the last 8 endpoints which were sent, except for the favorites. A search looks only in the whole list, so it finds each endpoint once.

Both belong to the API, whatever its environment is, and to the user, so they do not show up as a change in Git. Only the method and the path are kept, never what was filled in. An endpoint which is no longer in the document is not shown, but comes back together with it.

### The body of a request

The body starts from an example made from its schema. **Form** and **JSON** show the same body, so what is written in one of them is also in the other.

![The body of a request as a form, and under it the answer](docs/images/form.png)

* An empty field is not sent. **Clear** empties all of them, and **Example** fills them in again. What is required has a `*`, and is named above the form while it is missing.
* The objects inside open like boxes. The items of a list are added, copied and removed one by one. A list with more than 100 items is shown as JSON.
* A field takes a variable too, such as `{{customerId}}`. For a number it is sent without quotes.
* A value of the wrong type is red, but it is sent all the same, to test how the server answers.
* `null` and an empty text are written in **JSON**. The form keeps them, together with the properties which the schema does not have.
* When a schema has alternatives (`oneOf`, `anyOf`), the form has the fields of the first one. The others are written in **JSON**.

Bodies and answers are `application/json` whenever the document has it. Only an endpoint which does not, such as one which takes a file, uses the format from its document.

### Saved values

**Saved values**, at the top right of the request, keeps what is filled in under a name, such as *Test client*, and fills it in again later. Each endpoint has its own.

![The saved values of an endpoint, with those of the test client filled in](docs/images/values.png)

* The parameters, the headers and the body are saved, as they are written. What is not the same in all the environments can stay a variable, such as `{{customerId}}`, and then the same values are good for each of them.
* The whole form is filled in, and what the values do not have is left empty. **Put back what was there before** undoes it. Nothing is sent until **Send**.
* To change some values, fill them in, correct them and save them again under the same name.
* In the [commands](#commands), `fill client` finds **Fill in Test client**, also from another endpoint, which is then opened.
* They are files of the [workspace](#workspaces), so everybody who has it can use them. A password or a token does not belong there. The application warns about what looks like one, by its name, and proposes a secret variable in its place.
* A chosen file is not saved, and never comes from the saved values, because somebody else could make it one of your own.
* What the endpoint no longer has, after its document changed, is named above the form. When its path is another one, write the new one after `endpoint` in the file.

### The Table tab

* **On the left**, the parts of the model. A click on `orders` shows the orders of all the customers in a single table.
* **In the middle**, the records of the chosen part. A small object inside a record becomes a group of columns (**Group columns**). A list opens in its cell (`▸`) or as a table of its own (`⤢`). The columns without any value are hidden, with a link which shows them.
* **On the right**, the whole chosen record (**Details**). The arrows go to the next one.
* `Enter` or a double click opens a record, `Backspace` goes back, and the path above the table goes to any level.

When the answer has the list inside a usual wrapper, such as `content` or `items`, the table starts from the list. The page and the total are shown above it.

In a search, `Enter` and `Shift+Enter` go through the rows found. A search leaves only the rows and the branches with a match, at any depth. The columns sort by a click on their title. A right click copies a value, its JSON or its path.

### Filtering by columns

The field above the table leaves only the rows which meet all the conditions, together with the search:

| Condition                         | What it keeps                                                                            |
|-----------------------------------|------------------------------------------------------------------------------------------|
| `status = FAILED, total > 100`    | The rows for which both are true. A comma stands between the conditions                  |
| `status != OK`                    | All the others, also those without a status                                              |
| `createdAt >= 2026-12-01`         | Numbers by their size, and dates by their order, written as in the answer. `>`, `<` and `<=` work too |
| `name ~ ann`                      | The values which have the text in them                                                   |
| `note = ""`                       | The rows without a value: missing, `null` or empty. `note != ""` keeps the others        |
| `address.city = Cluj`             | What is inside an object                                                                 |
| `orders.total > 100`              | The rows with at least one such item in their list                                       |
| `name = "Pop, Ann"`               | A value with a comma goes between quotes, and a quote inside it is written twice         |

Capital and small letters are the same. A right click on a value keeps only the rows which have it, or leaves them out, and one on the title of a column starts a condition. `Esc` clears the filter. A condition with a mistake is explained next to the field and does not count, but the others do. Each part of the answer has its own filter, which stays there for the next **Send**.

### The summary of a column

A right click on the title of a column, or on one of its values, and then **Summary of …** says about the rows which are shown now, so after the search and the filter:

* how many of them have no value: missing, `null`, an empty text or an empty list;
* how many different values there are, and the 50 most frequent ones, each with its number of rows;
* the smallest and the largest value: by size for numbers, also when they are sent as texts, and by order for dates and other texts.

![The summary of the column status, for the rows left by a filter](docs/images/summary.png)

A click on a value keeps only the rows which have it. In a list, each item counts, but only once for each row. `OK` and `ok` are two values here, although a filter takes them as the same. The objects are not looked into: a list of objects is opened as a table (`⤢`), whose columns have a summary of their own.

### Finding values with JSONPath

**JSONPath**, above the table, opens a field for an expression which looks in the whole answer. `Enter` shows what it finds as a table, with the path of each value, to be filtered, sorted, summed up and exported like any other:

| Expression                                               | What it finds                                                                  |
|----------------------------------------------------------|--------------------------------------------------------------------------------|
| `$.items[*].customer.name`                               | A value of each item                                                           |
| `$.items[0]`, `$.items[-1]`, `$.items[0:10]`             | The first item, the last one, and the first ten                                |
| `$..id`                                                  | Everything with this name, at any depth                                        |
| `$.items[0]['first name', 'age']`                        | Several properties. A name with spaces goes between quotes                     |
| `$.items[?@.status == 'FAILED' && @.total > 100]`        | The items for which it is true. `\|\|`, `!` and brackets work too                |
| `$.items[?@.total > $.limit]`                            | Compared with another value of the answer                                      |
| `$.items[?@.error]`, `$.items[?!@.error]`                | The items which have the property, even with `null`, and those which do not    |
| `$.items[?length(@.lines) == 0]`                         | By the size of a list, of an object or of a text. `count()` counts what is found |
| `$.items[?search(@.name, '^An')]`                        | By a regular expression. `match()` asks for the whole text                     |

![The errors of the failed orders, found with an expression](docs/images/jsonpath.png)

It is the JSONPath of [RFC 9535](https://www.rfc-editor.org/rfc/rfc9535), with a few liberties: the `$.` at the beginning may be missing, a single `=` is enough, and a comparison with several values, such as `@.tags[*] == 'vip'`, is true when it is true for one of them. The regular expressions are those of Java. A backslash in a text is written twice, as in `'\\d+'`. Unlike in the filter, capital and small letters are not the same; `(?i)` at the beginning of a regular expression makes them so.

The path of a single object or list, such as the one from **Copy path**, opens it. As long as the field is open, the expression is run again after each **Send**. A click on **JSONPath** closes it and goes back to the table from before.

### Saving a table

**Export…**, above the table, saves it for Excel or as CSV, as it is shown: only the rows left by the search and the filter, in their order, and only the visible columns. The ones which are not needed are hidden with the `⋮` at the right of the titles. **Save…**, further up, saves the whole answer as it was received.

* The columns inside a group have its name too, such as `customer.city`. When the rows come from many lists, their path is the first column.
* A list, or an object which is not a group of columns, is written as JSON in its cell. A missing value and `null` are both empty.
* **Excel** gets numbers and texts as they are in the answer. A number with more than 15 digits, such as a long id, is saved as text, because Excel would change its last digits. A text longer than 32,767 characters is cut, and the application says so. The most it takes is 1,048,575 rows.
* **CSV** has no such limits. It is in UTF-8, with commas. A text which a spreadsheet would run as a formula, such as one which starts with `=`, gets a `'` in front of it. To look at the data in Excel, the other format is the better one.

### Big answers

An answer of a hundred megabytes or more can be walked through like a small one. It is read, searched, sorted and compared in the background, so the window does not freeze, and only the rows which are seen are drawn. What is different from a small answer:

* In the **Tree** tab, and in a comparison, a list with more than 1,000 items is split into groups of 1,000.
* A table has at most 200 columns, and says how many there are in all. The whole record is in **Details**, and the filter and the search also find what is in the other columns.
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
        ├── environments/
        │   ├── test.yaml     name, server, production, variables, secrets
        │   └── production.yaml
        └── values/
            └── test-client-post-orders.yaml
```

An environment:

```yaml
name: TEST
server: https://test.company.com/orders
production: false
variables:
  customerId: 7
secrets:
  - token
```

The saved values of an endpoint, where `parameters`, `headers` and `body` are there only when they have something:

```yaml
name: Test client
endpoint: PUT /orders/{id}
parameters:
  path:
    id: 1050
  query:
    notify: false
body: |-
  {
    "customerId": {{customerId}}
  }
```

* **To share one**, send the folder, or use **Export to a zip…** in the menu of the workspace. The others use **Open a folder…** or **Import from a zip…**.
* **The secrets are not in it**, only their names. Do not put a password in an ordinary variable. One which was already committed to Git stays in its history, even after it is marked as secret.
* **What is in use** (the API, the environment, the favorite and the recent endpoints) is remembered for each user, so it does not show up as a change in Git.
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

![The differences between the orders of DEV and those of TEST](docs/images/comparison.png)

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
| `memory`     | `keep-responses`                                             | When it is `false`, only the answers which are seen and the last one stay in memory |
| `appearance` | `theme`, `response-on-the-right`                             | `LIGHT` or `DARK`, and where the answer is                              |
| `documents`  | `open-last`                                                  | Whether the API used last is opened at start                              |
| `network`    | `proxy`, `trust-all-certificates`                            | How the servers are reached                                             |
| `comparison` | `ignored-fields`                                             | The properties left out of a comparison, separated by commas            |

This is the dark theme, with the **Tree** tab:

![An answer as a tree, in the dark theme](docs/images/dark.png)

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
| `workspaces.yaml`       | The list of the workspaces, what was used last in each of them, and the favorite and the recent endpoints   |
| `workspaces/personal`   | The first workspace                                                                                         |
| `secrets.yaml`          | The secrets and what was entered in **Authorize**, encrypted by Windows for this user on this computer. On other systems they are kept only in memory |
| `application.log`       | The log                                                                                                     |

The secrets and the favorites belong to the path of the workspace, so they must be entered again after its folder is moved. To use another directory, add `--apiexplorer.data-directory=D:/data` at the end of the command.

## Structure

The class `Components` creates the services and the views, and gives each of them what it needs.

| Package   | Content                                                                          |
|-----------|----------------------------------------------------------------------------------|
| `openapi` | Reads the documents, and makes examples from their schemas                       |
| `http`    | Builds and sends the requests                                                    |
| `json`    | What the views need to know about an answer: columns, order, search, filters, JSONPath, summaries, differences |
| `form`    | The form of a JSON body, without its window                                      |
| `export`  | Writes a table for Excel or as CSV                                               |
| `service`, `storage`, `domain` | The workspaces, the settings, the secrets and their files   |
| `view`    | The window. The views are created on the thread of JavaFX                        |
