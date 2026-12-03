# PRPs

A PRP (product requirements prompt) describes one feature: what to build, how we'll know it works, and how the work is split into tasks. `ecommerce-web-app.md` is the reference for the format.

## How feature work runs here

The work is done by a small team of Claude agents, defined in `.claude/agents/`:

| Agent | Model | Job |
|---|---|---|
| leader | Opus | Reads the codebase, writes the PRP and task breakdown, hands out tasks, checks results, reports back |
| coder | Sonnet | Writes application code |
| tester | Sonnet | Proves the feature works with integration and system tests |
| reviewer | Sonnet | Reviews the diff and approves it or asks for changes |

The leader doesn't write code. Each task goes coder, then tester, then reviewer, then back to the leader. Failures loop back to the coder, with a limit on the number of rounds. The Definition of done is in `CLAUDE.md`.

## Running it locally

Agent teams are an experimental Claude Code feature, so each person turns them on in their own `.claude/settings.local.json`. That file is not committed.

```json
{
  "agent": "leader",
  "teammateMode": "tmux",
  "env": { "CLAUDE_CODE_EXPERIMENTAL_AGENT_TEAMS": "1" }
}
```

- `"agent": "leader"` makes your main session run as the leader.
- `teammateMode: "tmux"` shows each teammate in its own tmux pane.
- Set the env value to `"0"` to run the same workflow with plain subagents instead of a team.

Then start Claude inside tmux:

```bash
tmux new -s ecommerce
claude
```

## Example request

```
Start the agent team for this feature: login -> send a confirmation email via Kafka
-> the user confirms from the email -> the logged-in user is stored in the session; plus logout.
Spawn teammates coder, tester and reviewer from their agent types, write the PRP and
task breakdown, then run the workflow until the Definition of done is met.
```

You don't need to repeat the workflow rules in the request. They live in the agent files.
