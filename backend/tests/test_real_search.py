# Tests Exa evidence that verifies and retrieves claim to Exa search API to find web search results
# This is an integration test for Exa search only. It does not evaluate the credibility of sources or determine whether a claim is true, misleading, or a scam.

import asyncio
from dotenv import load_dotenv

from app.real_verifier import _search_evidence

load_dotenv()


async def main():
    claim = "You have been selected to receive a FREE $50 shopping voucher."

    results = await _search_evidence(claim)

    print(f"\nNumber of results: {len(results)}")

    for index, result in enumerate(results, start=1):
        print(f"\n--- Source {index} ---")
        print("Title:", result.get("title"))
        print("URL:", result.get("url"))
        print("Text:", (result.get("text") or "")[:500])


asyncio.run(main())