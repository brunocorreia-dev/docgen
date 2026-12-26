# Uploader

Sends the content of a file to a server, in parts.

## Settings

They are read from a JSON file.

| Name | Default | What it is |
|---|---|---|
| `server` | | Address of the server. It has to be there |
| `chunk_kb` | 256 | Size of each part, from 1 to 1024 |
| `timeout` | 30 | Seconds to wait for an answer, from 1 to 300 |
| `retries` | 2 | Times to try again to send a part that failed, from 0 to 5 |

## Tests

```bash
python3 -m unittest discover -s tests
```
