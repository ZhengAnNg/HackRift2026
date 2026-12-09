# Tests the complete real verification pipeline by passing a test screenshot and user question through Gemini claim extraction, Exa evidence retrieval,
# and Gemini evidence analysis. Prints the final structured verification result, including verdict, explanation, recommendation, indicators, and sources.
import asyncio
from pathlib import Path
from dotenv import load_dotenv

load_dotenv()

from app.real_verifier import verify


async def main():
    image_path = Path(__file__).parent.parent / "test_images" / "generated_ai_scam.jpg"
    image = image_path.read_bytes()

    result = await verify(
        image=image,
        mime="image/jpeg",
        transcript="Is this a scam?",
        language="en"
    )

    print(result.model_dump_json(indent=4))


asyncio.run(main())
