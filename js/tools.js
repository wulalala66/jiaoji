/* ============================================================
   胶记 · 工具：拉伸强度平均值 / 断裂伸长率
   只算不存，刷新即清空。
   ============================================================ */

import { el } from "./utils.js";

const fmt = (v, d) => v.toFixed(d);

/** 十以内三位小数：敲 2 3 4 5 → 2.345 */
const decDigits = (raw) => {
  const d = String(raw).replace(/\D/g, "").slice(0, 4);
  if (!d) return "";
  return d.length === 1 ? d : d[0] + "." + d.slice(1);
};

/** 整数：最多三位 */
const intDigits = (raw) => String(raw).replace(/\D/g, "").slice(0, 3);

/**
 * 造一组三个输入框 + 结果区。
 * @returns {{ node: HTMLElement }} 根节点
 */
function card({ title, subtitle, labels, format, compute, resultBoxes }) {
  const inputs = [];
  const boxNodes = [];

  const recalc = () => {
    const nums = inputs.map((i) => {
      const s = i.value.trim();
      if (!s) return null;
      const n = Number(s);
      return Number.isFinite(n) ? n : null;
    });
    const filled = nums.filter((n) => n !== null);
    const r = filled.length > 0 ? compute(filled) : null;
    resultBoxes.forEach((b, idx) => {
      const v = r ? b.value(r) : "—";
      boxNodes[idx].querySelector(".result-value").textContent = v;
      boxNodes[idx].querySelector(".result-value").classList.toggle("dim", !r);
    });
  };

  inputs.push(
    ...labels.map((label, index) => {
      const input = el("input", {
        class: "input num",
        type: "text",
        inputmode: "numeric",
        autocomplete: "off",
        value: "",
        oninput: (e) => {
          const v = format(e.target.value);
          if (e.target.value !== v) e.target.value = v;
          recalc();
        },
        onkeydown: (e) => {
          if (e.key === "Enter" && index < labels.length - 1) {
            e.preventDefault();
            inputs[index + 1]?.focus();
          }
        },
      });
      return input;
    })
  );

  const fields = labels.map((label, i) =>
    el("label", { class: "field" }, el("span", { class: "field-label" }, label), inputs[i])
  );

  const boxes = resultBoxes.map((b) => {
    const node = el(
      "div",
      { class: "result-box" },
      el("div", { class: "result-label" }, b.label),
      el("div", { class: "result-value dim" }, "—")
    );
    boxNodes.push(node);
    return node;
  });

  return el(
    "section",
    { class: "card" },
    el(
      "div",
      { class: "card-title" },
      title,
      subtitle ? el("span", { class: "hint" }, " · " + subtitle) : null
    ),
    el("div", { class: `grid-${labels.length}` }, ...fields),
    el(
      "div",
      { class: `result-row ${resultBoxes.length === 2 ? "two" : "one"}` },
      ...boxes
    )
  );
}

export function renderTools(root) {
  root.appendChild(
    el(
      "header",
      { class: "page-head" },
      el("div", null, el("h1", null, "工具"), el("p", { class: "page-sub" }, "拉伸强度 · 断裂伸长率"))
    )
  );

  root.appendChild(
    card({
      title: "拉伸强度",
      labels: ["第 1 次", "第 2 次", "第 3 次"],
      format: decDigits,
      compute: (n) => n.reduce((a, b) => a + b, 0) / n.length,
      resultBoxes: [{ label: "平均值（MPa）", value: (avg) => fmt(avg, 3) }],
    })
  );

  root.appendChild(
    card({
      title: "断裂伸长率",
      labels: ["第 1 次", "第 2 次", "第 3 次"],
      format: intDigits,
      compute: (n) => {
        const avg = n.reduce((a, b) => a + b, 0) / n.length;
        return { avg, ratio: avg / 25 };
      },
      resultBoxes: [
        { label: "平均值", value: (r) => fmt(r.avg, 1) },
        { label: "断裂伸长率", value: (r) => fmt(r.ratio * 100, 1) + " %" },
      ],
    })
  );

  // 结果卡片下面补一行「÷25 的比值」，看的时候心里有数
  const elongCard = root.lastChild;
  const note = el("p", { class: "hint" });
  elongCard.appendChild(note);
  const refreshNote = () => {
    const inputs = elongCard.querySelectorAll("input");
    const nums = [...inputs]
      .map((i) => Number(i.value.trim()))
      .filter((n, idx) => inputs[idx].value.trim() !== "" && Number.isFinite(n));
    if (nums.length > 0) {
      const avg = nums.reduce((a, b) => a + b, 0) / nums.length;
      note.textContent = `平均值 ÷ 25 = ${fmt(avg / 25, 2)}`;
    } else {
      note.textContent = "";
    }
  };
  elongCard.addEventListener("input", refreshNote);

  root.appendChild(
    el(
      "div",
      { class: "row-gap" },
      el(
        "button",
        {
          class: "btn btn-ghost",
          type: "button",
          onclick: () => {
            root.querySelectorAll("input.num").forEach((i) => {
              i.value = "";
              i.dispatchEvent(new Event("input", { bubbles: true }));
            });
          },
        },
        "清空"
      )
    )
  );
}
