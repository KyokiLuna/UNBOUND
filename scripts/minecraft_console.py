"""Minecraft can exit zero after a background worker fails."""


def runtime_failure(text):
    for marker in ('Caught exception in thread ', 'Exception in thread "', 'java.lang.OutOfMemoryError'):
        if marker in text:
            return marker
    return None
