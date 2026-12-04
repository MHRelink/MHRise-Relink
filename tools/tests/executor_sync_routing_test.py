"""Check real executor wiring; barrier contracts do not replace device validation."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]


class ExecutorSyncRoutingTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
        start = cls.source.index("void Executor::dispatch(")
        end = cls.source.index("PicturePath Executor::blit(", start)
        cls.dispatch = cls.source[start:end]

    def test_all_resources_contribute_before_bindless_filter(self):
        scope = self.dispatch[self.dispatch.index("AccessScope dispatch_access{"):]
        reads = scope.index("dispatch_access.access |= r.kind == Resource::UniformBuffer")
        writes = scope.index("if (shader_writes_storage(r)) dispatch_access.access |= VK_ACCESS_SHADER_WRITE_BIT;")
        image_filter = scope.index("if (r.kind != Resource::Texture && r.kind != Resource::Image) continue;")
        bindless_filter = scope.index("if (r.set) continue;")
        self.assertLess(reads, writes)
        self.assertLess(writes, image_filter)
        self.assertLess(image_filter, bindless_filter)

    def test_dispatch_keeps_complete_dependency_chain_without_full_fallback(self):
        body = self.dispatch
        before = body.index("sync_memory(cmd_, prior_writes, dispatch_access);")
        indirect = body.index("vkCmdDispatchIndirect(")
        direct = body.index("vkCmdDispatch(")
        after = body.index("sync_memory(cmd_, {dispatch_access.stage, write_access}, later_access);")
        self.assertEqual(body.count("sync_memory("), 2)
        self.assertLess(before, indirect)
        self.assertLess(before, direct)
        self.assertLess(indirect, after)
        self.assertLess(direct, after)
        self.assertIn("AccessScope dispatch_access{VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0};", body)
        self.assertIn("dispatch_access.access & (VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT)", body)
        self.assertNotIn("full_barrier(", body)
        self.assertNotIn("fragments_barrier_open_", self.source)

    def test_indirect_and_workaround_scopes_and_order_are_preserved(self):
        body = self.dispatch
        before = body.index("sync_memory(cmd_, prior_writes, dispatch_access);")
        self.assertLess(body.index("dispatch_access.stage |= VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT;"), before)
        self.assertLess(body.index("dispatch_access.access |= VK_ACCESS_INDIRECT_COMMAND_READ_BIT;"), before)
        marker = body.index("if (fill_quirk_ || crumbs_on_)")
        self.assertLess(marker, body.index("dispatch_access.stage |= transfer_write.stage;"))
        self.assertLess(body.index("dispatch_access.access |= transfer_write.access;"), before)
        fill_before = body.index("vkCmdFillBuffer(cmd_, crumb_buffer_, 8, 4, ++fill_count_);")
        note = body.index("note_gpu_work();", before)
        dispatch = body.index("vkCmdDispatchIndirect(")
        after = body.index("sync_memory(cmd_, {dispatch_access.stage, write_access}, later_access);")
        fill_after = body.index("vkCmdFillBuffer(cmd_, crumb_buffer_, 12, 4, fill_count_);")
        self.assertLess(before, fill_before)
        self.assertLess(fill_before, note)
        self.assertLess(note, dispatch)
        self.assertLess(after, fill_after)


if __name__ == "__main__":
    unittest.main()
