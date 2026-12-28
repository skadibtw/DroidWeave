# Run in the fetched dynarmic's source folder (FetchContent's PATCH_COMMAND):
# six changes to it, made by string replacement so that they apply whatever
# the checkout's line endings, and again on a tree that already has them.
#
# 1. Win.apk runs dynarmic with Unsafe_InaccurateNaN (arm64_jit.cpp), which is
# meant to change only which NaN a result is. For FRECPS and FRSQRTS (scalar
# and vector) it also dropped their special case: 0 times infinity is 2.0
# (1.5), not NaN, which keeps a NEON reciprocal or 1/sqrt estimate of 0 at
# infinity. Those four fast paths are turned off; dynarmic's exact path (an
# FMA and a check) runs instead.
set(fast "&& ctx.HasOptimization(OptimizationFlag::Unsafe_InaccurateNaN)) {")
set(fp "src/dynarmic/backend/x64/emit_x64_floating_point.cpp")
set(vfp "src/dynarmic/backend/x64/emit_x64_vector_floating_point.cpp")
set(off "&& false /* Win.apk: the step has special cases (0 * inf) besides NaNs */) {")
foreach(spec
    "${fp}@if (code.HasHostFeature(HostFeature::FMA) "
    "${fp}@if (code.HasHostFeature(HostFeature::FMA | HostFeature::AVX) "
    "${vfp}@if (code.HasHostFeature(HostFeature::FMA | HostFeature::AVX) ")
  string(REPLACE "@" ";" parts "${spec}")
  list(GET parts 0 file)
  list(GET parts 1 head)
  file(READ "${file}" text)
  string(REPLACE "${head}${fast}" "${head}${off}" text "${text}")
  file(WRITE "${file}" "${text}")
endforeach()
# Two in each file: the scalar and vector RecipStepFused and RSqrtStepFused.
foreach(file "${fp}" "${vfp}")
  file(READ "${file}" text)
  string(REGEX MATCHALL "Win\\.apk: the step has special cases" found "${text}")
  list(LENGTH found n)
  if(NOT n EQUAL 2)
    message(FATAL_ERROR "dynarmic_patch.cmake: ${file} changed upstream (${n} of 2 places found)")
  endif()
endforeach()

# 2. A fault in a guest load or store goes to the app's signal handler with the
# registers as they are there (arm64_jit.cpp, check_halt_on_memory_access), for
# which dynarmic leaves out its whole get/set elimination: every register read
# and write of a block then goes to memory. Only one half of the pass is in the
# way, dropping a register's write because the block writes it again later. It
# runs, and keeps the writes made before a load or store.
set(iface "src/dynarmic/backend/x64/a64_interface.cpp")
file(READ "${iface}" text)
string(REPLACE "OptimizationFlag::GetSetElimination) && !conf.check_halt_on_memory_access)"
               "OptimizationFlag::GetSetElimination) /* Win.apk: keeps the writes before a load or store */)"
               text "${text}")
file(WRITE "${iface}" "${text}")
if(NOT text MATCHES "Win\\.apk: keeps the writes")
  message(FATAL_ERROR "dynarmic_patch.cmake: ${iface} changed upstream")
endif()
set(pass "src/dynarmic/ir/opt/a64_get_set_elimination_pass.cpp")
file(READ "${pass}" text)
if(NOT text MATCHES "Win\\.apk: what was written")
  string(REPLACE "        default: {"
"        default: {
            if (inst->IsMemoryReadOrWrite()) {  // Win.apk: what was written before it stays written
                for (auto& info : reg_info) info.set_instruction_present = false;
                for (auto& info : vec_info) info.set_instruction_present = false;
                sp_info.set_instruction_present = false;
                nzcv_info.set_instruction_present = false;
            }"
                 text "${text}")
  file(WRITE "${pass}" "${text}")
endif()
if(NOT text MATCHES "Win\\.apk: what was written")
  message(FATAL_ERROR "dynarmic_patch.cmake: ${pass} changed upstream")
endif()

# 3. A load whose result nothing uses still faults: it is how a managed
# runtime's code checks a pointer for null (ldr wzr, [x0]). dynarmic takes it
# for dead code.
set(inst "src/dynarmic/ir/microinstruction.cpp")
file(READ "${inst}" text)
if(NOT text MATCHES "Win\\.apk: a load may fault")
  string(REGEX REPLACE "(bool Inst::MayHaveSideEffects\\(\\) const {[^}]*return )"
                       "\\1IsMemoryRead()  /* Win.apk: a load may fault */\n        || " text "${text}")
  file(WRITE "${inst}" "${text}")
endif()
if(NOT text MATCHES "Win\\.apk: a load may fault")
  message(FATAL_ERROR "dynarmic_patch.cmake: ${inst} changed upstream")
endif()

# 4. Each Dynarmic engine commits 16 MB of prelude code space in its
# constructor (the constant pool has its own commit), before it translates a
# single block. An app with a thread per task (TikTok had ~120) therefore
# commits ~2.2 GB of mostly untouched private memory. The prelude is small and
# blocks are committed as they are emitted (EnsureMemoryCommitted as the block
# pointer advances, with a 1 MB reserve in GetBlock), so 2 MB is plenty and the
# rest is committed only when needed.
set(boc "src/dynarmic/backend/x64/block_of_code.cpp")
file(READ "${boc}" text)
if(NOT text MATCHES "Win\\.apk: prelude")
  string(REPLACE "constexpr size_t PRELUDE_COMMIT_SIZE = 16 * 1024 * 1024;"
                 "constexpr size_t PRELUDE_COMMIT_SIZE = 2 * 1024 * 1024;  /* Win.apk: prelude grows on demand */"
                 text "${text}")
  file(WRITE "${boc}" "${text}")
endif()
if(NOT text MATCHES "Win\\.apk: prelude")
  message(FATAL_ERROR "dynarmic_patch.cmake: ${boc} changed upstream")
endif()

# 5. Each A64 JIT engine keeps its fast dispatch cache in the engine: 16 MB of
# FastDispatchEntry (0x100000 16-byte entries) per engine, so an app with a
# thread per task (~150) holds ~2.4 GB of mostly empty private memory. A64's
# entries are a direct-mapped cache, not an index: every hit compares the full
# location descriptor (a64_emit_x64.cpp) and a mismatch goes to the lookup and
# overwrite path, so collisions stay correct. 1 MB (0x10000 entries) matches
# A32's table; the mask derives from the one size constant below.
set(a64hdr "src/dynarmic/backend/x64/a64_emit_x64.h")
file(READ "${a64hdr}" text)
if(NOT text MATCHES "Win\\.apk: 1 MiB fast dispatch table")
  string(REPLACE "    static constexpr u64 fast_dispatch_table_mask = 0xFFFFF0;\n    static constexpr size_t fast_dispatch_table_size = 0x100000;"
                 "    static constexpr size_t fast_dispatch_table_size = 0x10000;  /* Win.apk: 1 MiB fast dispatch table */\n    static constexpr u64 fast_dispatch_table_mask = (fast_dispatch_table_size - 1) * sizeof(FastDispatchEntry);"
                 text "${text}")
  if(NOT text MATCHES "Win\\.apk: 1 MiB fast dispatch table")
    message(FATAL_ERROR "dynarmic_patch.cmake: ${a64hdr} changed upstream")
  endif()
  file(WRITE "${a64hdr}" "${text}")
endif()
string(FIND "${text}" "static constexpr size_t fast_dispatch_table_size = 0x10000;" a64_size_at)
string(FIND "${text}" "static constexpr u64 fast_dispatch_table_mask = (fast_dispatch_table_size - 1) * sizeof(FastDispatchEntry);" a64_mask_at)
string(REGEX MATCHALL "Win\\.apk: 1 MiB fast dispatch table" a64_markers "${text}")
list(LENGTH a64_markers a64_marker_count)
if(NOT a64_marker_count EQUAL 1)
  message(FATAL_ERROR "dynarmic_patch.cmake: ${a64hdr} changed upstream")
endif()
if(a64_size_at EQUAL -1 OR a64_mask_at EQUAL -1)
  message(FATAL_ERROR "dynarmic_patch.cmake: ${a64hdr} changed upstream")
endif()

# 6. A 32-bit exclusive read saves only its 4 bytes into the 64-bit
# exclusive_values slot; after a previous 64-bit exclusive read the upper
# 32 bits stay stale. A later 64-bit exclusive store then compares the full
# 64-bit value with stale upper bits under CAS64 and fails forever in a
# 32-bit-read/64-bit-store loop. Only the 32-bit save is widened to the 64-bit
# zero-extended value (other sizes stay unchanged; the guest load keeps its
# width and no neighbouring word is read); the fallback monitor zeros only
# the first 64-bit word when sizeof(T) == 4. CAS64, the 64-bit store and the
# fastmem-failure wrapped_fn (which emits mov r32, r32 via ZeroExtendFrom)
# stay unchanged, so mismatches still fail.
set(excl "src/dynarmic/backend/x64/emit_x64_memory.cpp.inc")
file(READ "${excl}" text)
if(NOT text MATCHES "Win\\.apk: zero-extended exclusive save")
  string(REPLACE "    code.mov(tmp, mcl::bit_cast<u64>(GetExclusiveMonitorValuePointer(conf.global_monitor, conf.processor_id)));\n    EmitWriteMemoryMov<bitsize>(code, tmp, value_idx, false);\n\n    EmitExclusiveUnlock(code, conf, tmp, tmp2.cvt32());"
                 "    code.mov(tmp, mcl::bit_cast<u64>(GetExclusiveMonitorValuePointer(conf.global_monitor, conf.processor_id)));\n    if constexpr (bitsize == 32) {\n        // Win.apk: zero-extended exclusive save; no stale tail for CAS64\n        EmitWriteMemoryMov<64>(code, tmp, value_idx, false);\n    } else {\n        EmitWriteMemoryMov<bitsize>(code, tmp, value_idx, false);\n    }\n\n    EmitExclusiveUnlock(code, conf, tmp, tmp2.cvt32());"
                 text "${text}")
  if(NOT text MATCHES "Win\\.apk: zero-extended exclusive save")
    message(FATAL_ERROR "dynarmic_patch.cmake: ${excl} changed upstream")
  endif()
  file(WRITE "${excl}" "${text}")
endif()
string(FIND "${text}" "if constexpr (bitsize == 32) {" excl_32_at)
string(FIND "${text}" "EmitWriteMemoryMov<64>(code, tmp, value_idx, false);" excl_save64_at)
string(FIND "${text}" "EmitWriteMemoryMov<bitsize>(code, tmp, value_idx, false);" excl_save_at)
string(REGEX MATCHALL "Win\\.apk: zero-extended exclusive save" excl_markers "${text}")
list(LENGTH excl_markers excl_marker_count)
if(NOT excl_marker_count EQUAL 1 OR excl_32_at EQUAL -1 OR excl_save64_at EQUAL -1 OR excl_save_at EQUAL -1)
  message(FATAL_ERROR "dynarmic_patch.cmake: ${excl} changed upstream")
endif()

set(mon "src/dynarmic/interface/exclusive_monitor.h")
file(READ "${mon}" text)
if(NOT text MATCHES "Win\\.apk: zero-extended exclusive save")
  string(REPLACE "        std::memcpy(exclusive_values[processor_id].data(), &value, sizeof(T));"
                 "        if constexpr (sizeof(T) == 4) {\n            exclusive_values[processor_id][0] = 0;  // Win.apk: zero-extended exclusive save; clear stale upper 32\n        }\n        std::memcpy(exclusive_values[processor_id].data(), &value, sizeof(T));"
                 text "${text}")
  if(NOT text MATCHES "Win\\.apk: zero-extended exclusive save")
    message(FATAL_ERROR "dynarmic_patch.cmake: ${mon} changed upstream")
  endif()
  file(WRITE "${mon}" "${text}")
endif()
string(FIND "${text}" "if constexpr (sizeof(T) == 4) {" mon_32_at)
string(FIND "${text}" "exclusive_values[processor_id][0] = 0;" mon_clear_at)
string(FIND "${text}" "std::memcpy(exclusive_values[processor_id].data(), &value, sizeof(T));" mon_copy_at)
string(REGEX MATCHALL "Win\\.apk: zero-extended exclusive save" mon_markers "${text}")
list(LENGTH mon_markers mon_marker_count)
if(NOT mon_marker_count EQUAL 1 OR mon_32_at EQUAL -1 OR mon_clear_at EQUAL -1 OR mon_copy_at EQUAL -1)
  message(FATAL_ERROR "dynarmic_patch.cmake: ${mon} changed upstream")
endif()
