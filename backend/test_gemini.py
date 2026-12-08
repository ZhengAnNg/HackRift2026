import os
from dotenv import load_dotenv
from google import genai

# Load API key from .env
load_dotenv()

# Create Gemini client
client = genai.Client(
    api_key=os.environ["GEMINI_API_KEY"]
)

# Send a simple test message
response = client.models.generate_content(
    model=os.getenv("GEMINI_MODEL", "gemini-3.8-flash"),
    contents="Reply with exactly: Gemini connection successful."
)

# Print Gemini's response
print(response.text)
