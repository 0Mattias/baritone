#!/usr/bin/env python3
"""delay.py with a line that isn't even: python3 -I uneven.py MS JITTER : each packet takes MS and up to JITTER more, in order"""
import asyncio, random, socket, sys
ms, jitter = float(sys.argv[1]), float(sys.argv[2]); LISTEN, SERVER = 25566, 25565
async def one_way(reader, writer):
    loop, queue = asyncio.get_running_loop(), asyncio.Queue()
    async def read():
        data = b'x'
        while data:
            try: data = await reader.read(65536)
            except OSError: data = b''
            queue.put_nowait((loop.time() + (ms + random.random() * jitter) / 1000, data))
    task = asyncio.create_task(read())
    try:
        while True:
            when, data = await queue.get()
            await asyncio.sleep(max(0, when - loop.time()))
            if not data: break
            writer.write(data); await writer.drain()
    except OSError: pass
    task.cancel(); writer.close()
async def join(reader, writer):
    try: r, w = await asyncio.open_connection('127.0.0.1', SERVER)
    except OSError as e: print(e); writer.close(); return
    for x in (writer, w): x.get_extra_info('socket').setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    await asyncio.gather(one_way(reader, w), one_way(r, writer))
async def main():
    async with await asyncio.start_server(join, '127.0.0.1', LISTEN) as server:
        print('ready', flush=True); await server.serve_forever()
try: asyncio.run(main())
except KeyboardInterrupt: pass
