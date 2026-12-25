#pragma once
#include <string>

namespace cewm {
// Queue a decoded barcode. The guest helper pastes the whole value and presses Enter immediately.
void ScanQueue(const std::string& utf8);
// Drive the injection state machine; call once per UI frame while the guest is running.
void ScanPump();
bool ScanBusy();
// Keep the guest running through paste, Enter and the PDA lookup. A hibernation snapshot parks the CPU.
void ScanHold(unsigned ms);
bool ScanHoldSave();
const char* ScanStatus();
// Android IME commits text into the focused guest field. ASCII goes in as keys; Chinese is pasted by ime_bridge.
void ImeSetShare(const std::string& share_dir);
void ImeCommit(const char* utf8);
void ImeKey(uint8_t vk);
}
