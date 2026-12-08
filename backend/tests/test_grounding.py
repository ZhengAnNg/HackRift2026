# Test Search grounding using EXA
# TThis is an experimental search test. It retrieves relevant web sources and their content but does not independently determine
# whether a claim is SUPPORTED, MISLEADING, UNVERIFIED.

POTENTIAL_SCAM
import os
import json
import httpx
from dotenv import load_dotenv

# 1. Load environment variables from .env
load_dotenv()

EXA_API_KEY = os.getenv("EXA_API_KEY")

if not EXA_API_KEY:
    raise ValueError("EXA_API_KEY not found in .env")

# 2. Connect to Exa
EXA_URL = "https://api.exa.ai/search"

# 3. Claim we want to investigate
claim = "Singapore MRT fares will increase by 50% starting next month."

# 4. Search the web using Exa
payload = {
    "query": claim,
    "type": "auto",
    "numResults": 5,
    "contents": {
        "text": {
            "maxCharacters": 2000
        }
    }
}

headers = {
    "x-api-key": EXA_API_KEY,
    "Content-Type": "application/json"
}

try:
    response = httpx.post(
        EXA_URL,
        headers=headers,
        json=payload,
        timeout=30.0
    )

    response.raise_for_status()
    data = response.json()

    # 5. Display search results
    results = data.get("results", [])

    print(f"\nClaim: {claim}")
    print(f"Number of results: {len(results)}")

    for index, result in enumerate(results, start=1):
        print(f"\n--- Source {index} ---")
        print("Title:", result.get("title", "No title"))
        print("URL:", result.get("url", "No URL"))
        print("Published date:", result.get("publishedDate", "Unknown"))
        print("Text:", result.get("text", "No text available"))

except httpx.HTTPStatusError as error:
    print("Exa API returned an error:")
    print(error.response.status_code)
    print(error.response.text)

except httpx.RequestError as error:
    print("Could not connect to Exa:")
    print(error)
