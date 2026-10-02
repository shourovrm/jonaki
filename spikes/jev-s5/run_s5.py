#!/usr/bin/env python3
"""Spike S-5 (D-022): ask Jev the decider's three per-message questions for
each labelled message in testdata/jev/s5-labels.json and save the raw answers.

    python3 spikes/jev-s5/run_s5.py run        # one Jev call per message, saves results/run-<time>.json
    python3 spikes/jev-s5/run_s5.py score FILE # accuracy, latency and cost from a saved run

The question wording mirrors deciders/jev (JevQuestions.kt); change both
together. The key is read from secrets.properties (OPENROUTER_API_KEY) in the
main checkout and is never written to the results.
"""
import json
import statistics
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

REPOSITORY = Path(__file__).resolve().parents[2]
LABELS_FILE = REPOSITORY / "testdata/jev/s5-labels.json"
SKILLS_FOLDER = REPOSITORY / "app/src/main/assets/skills"
RESULTS_FOLDER = Path(__file__).resolve().parent / "results"

ENDPOINT = "https://openrouter.ai/api/alpha/decisions"
MODEL = "typesafe/jev-1.13"
PRIVACY_FILTER = {"data_collection": "deny", "zdr": True}

# The app ignores slower answers; the spike waits longer so it can report how many would be ignored.
MEASURING_TIMEOUT_SECONDS = 10
APP_TIMEOUT_SECONDS = 1.5
CONFIDENCE_THRESHOLD = 0.6
SPIKE_BUDGET_USD = 0.05
NO_SKILL = "none_of_these"


def find_secrets_file():
    for folder in [REPOSITORY, *REPOSITORY.parents]:
        candidate = folder / "secrets.properties"
        if candidate.exists():
            return candidate
    sys.exit("no secrets.properties found above the repository")


def read_api_key():
    for line in find_secrets_file().read_text().splitlines():
        if line.startswith("OPENROUTER_API_KEY="):
            return line.split("=", 1)[1].strip()
    sys.exit("no OPENROUTER_API_KEY in secrets.properties")


def read_skill_descriptions():
    """name -> description from each built-in SKILL.md front matter (single-line values only)."""
    skills = {}
    for skill_file in sorted(SKILLS_FOLDER.glob("*/SKILL.md")):
        for line in skill_file.read_text().splitlines()[1:]:
            if line.strip() == "---":
                break
            if line.startswith("description:"):
                skills[skill_file.parent.name] = line.split(":", 1)[1].strip()
    return skills


def skill_question(skills):
    options = dict(skills)
    options[NO_SKILL] = ("No listed skill fits: conversation, questions, quick lookups, calculations, "
                         "remembering something, or a task none of the skills above describes.")
    return {
        "type": "choice",
        "instructions": "Which one skill (a saved instruction set) should the assistant load to handle `user_message`?",
        "criteria": options,
    }


def memory_question(fact_text):
    return {
        "type": "noul",
        "instructions": {
            "saved_fact": fact_text,
            "question": "Would the assistant answer or act on `user_message` better if it knew `saved_fact`?",
        },
        "criteria": {
            "true": "The fact changes or personalises the answer, or the message updates or contradicts the fact.",
            "false": "The fact has nothing to do with this message.",
        },
    }


def durable_question():
    return {
        "type": "noul",
        "instructions": "Does `user_message` state a lasting fact about the user or their life that is worth "
                        "saving for future conversations?",
        "criteria": {
            "true": "A fact that stays true for weeks or longer: family, home, job, health, preferences, plans, "
                    "dates, contact details, or something the user asks to remember.",
            "false": "A question, a request for a task, small talk, or something that only matters right now.",
        },
    }


def questions_for(skills, memories):
    questions = {"skill": skill_question(skills), "durable_fact": durable_question()}
    for memory in memories:
        questions[f"memory_{memory['id']}"] = memory_question(memory["text"])
    return questions


def ask_jev(api_key, message_text, questions):
    body = json.dumps({
        "model": MODEL,
        "provider": PRIVACY_FILTER,
        "state": {"user_message": message_text},
        "questions": questions,
    }).encode()
    request = urllib.request.Request(ENDPOINT, data=body, method="POST", headers={
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
    })
    started = time.monotonic()
    try:
        with urllib.request.urlopen(request, timeout=MEASURING_TIMEOUT_SECONDS) as response:
            payload = json.load(response)
    except urllib.error.HTTPError as error:
        return {"error": f"HTTP {error.code}: {error.read().decode(errors='replace')[:300]}"}, time.monotonic() - started
    except (urllib.error.URLError, TimeoutError) as error:
        return {"error": f"{type(error).__name__}: {error}"}, time.monotonic() - started
    return payload, time.monotonic() - started


def command_run():
    labels = json.loads(LABELS_FILE.read_text())
    skills = read_skill_descriptions()
    questions = questions_for(skills, labels["memories"])
    api_key = read_api_key()
    total_cost = 0.0
    records = []
    for message in labels["messages"]:
        if total_cost >= SPIKE_BUDGET_USD:
            print(f"stopped: spike budget ${SPIKE_BUDGET_USD} reached")
            break
        response, elapsed = ask_jev(api_key, message["text"], questions)
        cost = response.get("usage", {}).get("cost", 0.0)
        total_cost += cost
        records.append({"id": message["id"], "elapsed_seconds": round(elapsed, 3), "response": response})
        status = response.get("error", "ok")
        print(f"{message['id']}: {elapsed:.2f} s, ${cost:.6f}, {status}")
    RESULTS_FOLDER.mkdir(exist_ok=True)
    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    output = RESULTS_FOLDER / f"run-{stamp}.json"
    output.write_text(json.dumps({"model": MODEL, "skills": skills, "records": records}, ensure_ascii=False, indent=1))
    print(f"saved {output.relative_to(REPOSITORY)}; total ${total_cost:.6f}")


# ---------- scoring ----------

def skill_pick(answer):
    """The skill the app would act on, 'none' for a confident no-skill answer, None when unsure."""
    if answer["confidence"] < CONFIDENCE_THRESHOLD:
        return None
    return "none" if answer["choice"] == NO_SKILL else answer["choice"]


def noul_verdict(probability):
    """True or False when Jev is at least 0.6 sure either way, None in between."""
    if probability >= CONFIDENCE_THRESHOLD:
        return True
    if probability <= 1 - CONFIDENCE_THRESHOLD:
        return False
    return None


def percentage(part, whole):
    return f"{100 * part / whole:.0f}% ({part}/{whole})" if whole else "n/a"


def score_language(messages, records_by_id, memory_ids):
    counts = {name: 0 for name in (
        "messages", "skill_raw_right", "skill_acted", "skill_acted_right", "memory_exact_keep_unsure",
        "memory_exact_drop_unsure", "memory_relevant", "memory_relevant_kept", "memory_irrelevant",
        "memory_irrelevant_dropped", "durable_raw_right", "durable_acted", "durable_acted_right",
        "durable_true", "durable_true_flagged_no", "within_timeout")}
    for message in messages:
        record = records_by_id.get(message["id"])
        if record is None or "error" in record["response"]:
            continue
        answers = record["response"]["answers"]
        counts["messages"] += 1
        counts["within_timeout"] += record["elapsed_seconds"] <= APP_TIMEOUT_SECONDS

        raw_choice = "none" if answers["skill"]["choice"] == NO_SKILL else answers["skill"]["choice"]
        counts["skill_raw_right"] += raw_choice == message["skill"]
        pick = skill_pick(answers["skill"])
        if pick is not None:
            counts["skill_acted"] += 1
            counts["skill_acted_right"] += pick == message["skill"]

        expected = set(message["memories"])
        kept_with_unsure = set()
        kept_without_unsure = set()
        for memory_id in memory_ids:
            verdict = noul_verdict(answers[f"memory_{memory_id}"]["noul"])
            if verdict is not False:
                kept_with_unsure.add(memory_id)
            if verdict is True:
                kept_without_unsure.add(memory_id)
            if memory_id in expected:
                counts["memory_relevant"] += 1
                counts["memory_relevant_kept"] += verdict is not False
            else:
                counts["memory_irrelevant"] += 1
                counts["memory_irrelevant_dropped"] += verdict is False
        counts["memory_exact_keep_unsure"] += kept_with_unsure == expected
        counts["memory_exact_drop_unsure"] += kept_without_unsure == expected

        durable_probability = answers["durable_fact"]["noul"]
        counts["durable_raw_right"] += (durable_probability >= 0.5) == message["durable"]
        verdict = noul_verdict(durable_probability)
        if verdict is not None:
            counts["durable_acted"] += 1
            counts["durable_acted_right"] += verdict == message["durable"]
        if message["durable"]:
            counts["durable_true"] += 1
            counts["durable_true_flagged_no"] += verdict is False
    return counts


def command_score(results_path):
    labels = json.loads(LABELS_FILE.read_text())
    run = json.loads(Path(results_path).read_text())
    records_by_id = {record["id"]: record for record in run["records"]}
    memory_ids = [memory["id"] for memory in labels["memories"]]
    groups = {"en": [], "bn": [], "mixed": []}
    for message in labels["messages"]:
        groups[message["language"]].append(message)
    groups["all"] = labels["messages"]

    for language, messages in groups.items():
        counts = score_language(messages, records_by_id, memory_ids)
        n = counts["messages"]
        print(f"\n== {language}: {n} messages answered ==")
        print(f"skill, top choice right:              {percentage(counts['skill_raw_right'], n)}")
        print(f"skill, answers at >=0.6 confidence:   {percentage(counts['skill_acted'], n)}, "
              f"of which right {percentage(counts['skill_acted_right'], counts['skill_acted'])}")
        print(f"memory, exact set (unsure kept):      {percentage(counts['memory_exact_keep_unsure'], n)}")
        print(f"memory, exact set (unsure dropped):   {percentage(counts['memory_exact_drop_unsure'], n)}")
        print(f"memory, relevant facts kept:          "
              f"{percentage(counts['memory_relevant_kept'], counts['memory_relevant'])}")
        print(f"memory, irrelevant facts dropped:     "
              f"{percentage(counts['memory_irrelevant_dropped'], counts['memory_irrelevant'])}")
        print(f"durable, p>=0.5 right:                {percentage(counts['durable_raw_right'], n)}")
        print(f"durable, answers at >=0.6 either way: {percentage(counts['durable_acted'], n)}, "
              f"of which right {percentage(counts['durable_acted_right'], counts['durable_acted'])}")
        print(f"durable facts wrongly gated out:      "
              f"{percentage(counts['durable_true_flagged_no'], counts['durable_true'])}")
        print(f"answered within {APP_TIMEOUT_SECONDS} s:              {percentage(counts['within_timeout'], n)}")

    answered = [record for record in run["records"] if "error" not in record["response"]]
    latencies = sorted(record["elapsed_seconds"] for record in answered)
    costs = [record["response"].get("usage", {}).get("cost", 0.0) for record in answered]
    tokens = [record["response"].get("usage", {}).get("input_tokens", 0) for record in answered]
    failures = [record for record in run["records"] if "error" in record["response"]]
    p90_index = max(0, int(round(0.9 * len(latencies))) - 1)
    print(f"\nlatency: median {statistics.median(latencies):.2f} s, p90 {latencies[p90_index]:.2f} s, "
          f"max {latencies[-1]:.2f} s")
    print(f"cost: total ${sum(costs):.6f}, per call ${statistics.mean(costs):.6f}; "
          f"input tokens per call {statistics.mean(tokens):.0f}")
    print(f"failed calls: {len(failures)}" + "".join(f"\n  {r['id']}: {r['response']['error']}" for r in failures))

    print("\nwrong or unsure picks:")
    for message in labels["messages"]:
        record = records_by_id.get(message["id"])
        if record is None or "error" in record["response"]:
            continue
        answers = record["response"]["answers"]
        pick = skill_pick(answers["skill"])
        memory_kept = sorted(m for m in memory_ids if noul_verdict(answers[f"memory_{m}"]["noul"]) is not False)
        durable = answers["durable_fact"]["noul"]
        problems = []
        if pick != message["skill"]:
            problems.append(f"skill {answers['skill']['choice']} {answers['skill']['confidence']:.2f} "
                            f"(want {message['skill']})")
        if set(memory_kept) != set(message["memories"]):
            problems.append(f"memory {memory_kept} (want {message['memories']})")
        if noul_verdict(durable) != message["durable"]:
            problems.append(f"durable {durable:.2f} (want {message['durable']})")
        if problems:
            print(f"  {message['id']}: " + "; ".join(problems))


def main():
    arguments = sys.argv[1:]
    if arguments == ["run"]:
        command_run()
    elif len(arguments) == 2 and arguments[0] == "score":
        command_score(arguments[1])
    else:
        print(__doc__)
        sys.exit(2)


if __name__ == "__main__":
    main()
