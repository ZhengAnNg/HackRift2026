# Tests the Gemini claim extraction function in real_verifier.py using a sample screenshot.
# It verifies that the model can identify the main factual claim, determine whether clarification is needed, and return the extracted information in structured JSON format.
from pathlib import Path
from dotenv import load_dotenv

from app.real_verifier import _extract_claim

load_dotenv()

image_path = Path("test_images/generated_ai_scam.jpg")

if not image_path.exists():
    raise FileNotFoundError(image_path)

image = image_path.read_bytes()

result = _extract_claim(
    image=image,
    mime="image/jpeg",
    transcript="Is this a scam?"
)

print("\nExtraction result:")
print(result)