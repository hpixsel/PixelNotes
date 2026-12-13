# /// script
# requires-python = ">=3.11"
# dependencies = ["mcp>=1.12,<2"]
# ///
import asyncio
import sys
import tempfile
import zipfile
from pathlib import Path

from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client


async def test():
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "test.zip"
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("page.png", b"\x89PNG\r\n\x1a\n")
            archive.writestr("page.json", '{"data":"x"}')
            archive.writestr("README.txt", "Page 1")
        params = StdioServerParameters(
            command=sys.executable,
            args=[str(Path(__file__).with_name("pixelnotes_mcp.py")), str(path)],
        )
        async with stdio_client(params) as (reader, writer):
            async with ClientSession(reader, writer) as session:
                await session.initialize()
                assert len((await session.list_tools()).tools) == 4
                assert (await session.call_tool("source_info", {})).content[0].text == "Page 1"
                assert (await session.call_tool("page_image", {})).content[0].type == "image"
                assert (await session.call_tool("page_objects", {"offset": 1})).content[0].text == '"data":"x"}'
                args = {"markdown": "# Test"}
                assert not (await session.call_tool("save_review", args)).isError
                assert (await session.call_tool("save_review", args)).isError
                assert path.with_suffix(".review.md").read_text() == "# Test"


asyncio.run(test())
