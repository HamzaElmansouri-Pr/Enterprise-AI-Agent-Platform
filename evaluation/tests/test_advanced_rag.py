import unittest

from evaluation.advanced_rag import check_matches, summarize


class AdvancedRagTest(unittest.TestCase):
    def test_binary_ndcg_and_recall_use_existing_document_labels(self):
        row = dict(
            status="ok",
            relevant=["a", "b"],
            ranked=["x", "a", "b"],
            latencyMs=10,
            candidateCount=3,
        )
        result = summarize([row])
        self.assertEqual(result["recall@1"], 0)
        self.assertEqual(result["recall@3"], 1)
        self.assertEqual(result["mrr"], 0.5)
        self.assertAlmostEqual(result["ndcg@5"], 0.6934264036)

    def test_foreign_fabricated_duplicate_and_unbounded_results_fail(self):
        doc = {"a": dict(id="doc-a", filename="a.txt", scope="associated")}
        valid = dict(
            documentId="doc-a",
            filename="a.txt",
            chunkId="00000000-0000-0000-0000-000000000001",
            score=0.5,
        )
        check_matches(dict(results=[valid], candidateCount=1), doc)
        for result in (
            dict(results=[{**valid, "documentId": "foreign"}], candidateCount=1),
            dict(results=[{**valid, "chunkId": "S99"}], candidateCount=1),
            dict(results=[valid, valid], candidateCount=2),
            dict(results=[valid], candidateCount=61),
        ):
            with self.assertRaises(ValueError):
                check_matches(result, doc)
