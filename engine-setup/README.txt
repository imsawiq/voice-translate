Voice Translate engine setup

The speech engine is the program Voice Translate uses to recognise what
players say. It runs only on your computer. The mod from Modrinth installs it
with one button; this setup does the same steps outside the game, for the
CurseForge version of the mod and for anyone who prefers to run it themselves.

Windows
  install-windows.bat   the speech engine, about 180 MB plus a speech model
  add-voice-copying.bat optional: translations in the speaker's own voice, about 450 MB
  add-nvidia-gpu.bat    optional: NVIDIA's libraries for Whisper models, about 1.2 GB

Linux and macOS
  bash install.sh           the speech engine
  bash install.sh --voice   voice copying
  bash install.sh --gpu     NVIDIA's libraries (Linux only)

What it does: downloads uv from GitHub and checks it against a hash, lets uv
fetch Python and the engine's packages from PyPI (and PyTorch's site for voice
copying), and copies the engine scripts from the engine folder next to this
file. Speech models and voices are downloaded later by the engine, from
Hugging Face, when the mod first needs them.

Where it goes, and nothing anywhere else:
  Windows  %LOCALAPPDATA%\VoiceTranslateEngine
  Linux    ~/.local/share/voice-translate-engine
  macOS    ~/Library/Application Support/VoiceTranslateEngine
To remove it, delete that folder, or press "Remove the speech engine" in the
mod's Speech tab.

Running it again is safe: it brings the engine up to date and keeps what is
already downloaded.

Source: https://github.com/imsawiq/voice-translate


Установщик движка Voice Translate

Движок распознавания - программа, которой Voice Translate распознаёт речь
игроков. Он работает только на вашем компьютере. Мод с Modrinth ставит его
одной кнопкой; этот установщик делает то же самое вне игры, для версии мода с
CurseForge и для всех, кто хочет поставить его сам.

Windows
  install-windows.bat   движок распознавания, около 180 МБ и модель речи
  add-voice-copying.bat по желанию: перевод голосом самого говорящего, около 450 МБ
  add-nvidia-gpu.bat    по желанию: библиотеки NVIDIA для моделей Whisper, около 1,2 ГБ

Linux и macOS
  bash install.sh           движок распознавания
  bash install.sh --voice   копирование голоса
  bash install.sh --gpu     библиотеки NVIDIA (только Linux)

Всё ставится в одну папку (пути выше), больше никуда. Чтобы удалить, удалите
эту папку или нажмите «Удалить движок распознавания» на вкладке «Речь» в моде.
Запускать повторно можно: установщик обновит движок и оставит уже скачанное.
