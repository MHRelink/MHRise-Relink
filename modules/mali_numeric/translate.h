#pragma once

#include "mali_numeric/numeric_math.h"
#include "shader_recompiler/frontend/ir/ir_emitter.h"
#include "shader_recompiler/frontend/ir/modifiers.h"

namespace nvnshader::mali_numeric {

inline void apply(Shader::IR::Program& program, Shader::Stage stage, bool precise_trig, bool finite_colors) {
    if (!precise_trig && !finite_colors) return;
    for (Shader::IR::Block* block : program.post_order_blocks) {
        for (Shader::IR::Inst& inst : block->Instructions()) {
            const Shader::IR::Opcode op = inst.GetOpcode();
            if (precise_trig && (op == Shader::IR::Opcode::FPSin || op == Shader::IR::Opcode::FPCos)) {
                Shader::IR::IREmitter ir{*block, Shader::IR::Block::InstructionList::s_iterator_to(inst)};
                const Shader::IR::F32 x{inst.Arg(0)};
                const Shader::IR::F32 turns{ir.FPRoundEven(ir.FPMul(x, ir.Imm32(0.159154943091895f)))};
                const Shader::IR::F32 a{ir.FPFma(turns, ir.Imm32(-6.28318548202514648f), x)};
                inst.SetArg(0, ir.FPFma(turns, ir.Imm32(1.7484555e-7f), a));
            } else if (finite_colors && stage == Shader::Stage::Fragment && op == Shader::IR::Opcode::SetFragColor) {
                Shader::IR::IREmitter ir{*block, Shader::IR::Block::InstructionList::s_iterator_to(inst)};
                const Shader::IR::F32 value{inst.Arg(2)};
                const Shader::IR::F32 clamped{ir.FPClamp(value, ir.Imm32(-65504.0f), ir.Imm32(65504.0f))};
                inst.SetArg(2, ir.Select(ir.FPIsNan(value), ir.Imm32(0.0f), clamped));
            }
        }
    }
}

}  // namespace nvnshader::mali_numeric
