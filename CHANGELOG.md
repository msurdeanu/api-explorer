# Changelog

What changes in each version of API Explorer. The newest version is the first.

## 1.1 (2026-12-24)

* Several endpoints are open at once, each in its tab. Two of them can be side by side, such as the same request with other values.
* `Ctrl+Shift+P` opens a list with all that can be done: switch the environment, export, open an endpoint, an API or the settings.
* What is filled in for an endpoint is saved under a name, such as *Test client*, and filled in again later. The saved values are files of the workspace.
* The favorite and the recent endpoints of an API are at the top of its list.
* A table is saved for Excel or as CSV, with the rows and the columns which are shown.
* A JSONPath, such as `$.items[?@.status == 'FAILED'].customer`, finds values anywhere in an answer and shows them as a table.
* The summary of a column says how many values are different, which ones are the most frequent, the smallest and the largest, and how many are empty.
* The rows of a table are filtered by the values of its columns, such as `status = FAILED, total > 100`.

Corrected:

* A big answer with a long list of numbers could not be shown.
* The secrets are no longer lost when `secrets.yaml` cannot be read, nor when the application is open twice. **Authorize** no longer accepts by itself a server which somebody else has changed.
* What was changed in an API while its document was being read is no longer undone.
* A variable whose value has a quote, a backslash or a new line keeps a JSON body valid.
* A header filled in as a parameter is no longer sent twice, next to `Accept` or to the credentials.
* The files of a form are read while they are sent, so they may be larger than the memory.
* A file of a workspace which is not saved as UTF-8 no longer stops the others from being opened.
* The document of a Swagger UI page is also found when the name of its server starts with `docs` or `swagger`.
* The window no longer freezes with tens of thousands of differences, with thousands of columns, or with very big forms.

## 1.0 (2026-12-22)

The first version.

* Every endpoint of a Swagger 2.0 or OpenAPI 3.x document is a form, and its answer is shown as a table, a tree or text.
* Workspaces made of text files, with environments, variables and secrets.
* OAuth 2 tokens are obtained and renewed by the application: client credentials, login in the browser, user and password.
* The answers of two environments are compared side by side.
* Answers of a hundred megabytes or more are read, searched and sorted without freezing the window.
