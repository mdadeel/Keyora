# Edit, Tools and Adjust

**Why:** Undo and Redo stop working after one tap in many apps, the Edit panel can't extend a selection, tools can't be put
in the user's own order, and Adjust is cramped. Gboard is the model.

**Undo and Redo.** `performContextMenuAction` returns true once the call is sent, not once the app acts on it, so the Ctrl+Z
fallback never ran. Now: ask the app, and if its text did not change, send Ctrl+Z; if that changes nothing either, put back
what Keyora deleted last. Keyora's own restore is last because it is an edit itself, which the app's next undo would take back.
Cut with nothing selected says "Select text first".

**Edit.** Gboard's layout: tall left and right, up, Select and down between them, and a column with Select all (Cut while
something is selected), Copy, Paste and Delete. Under the arrows: line start, word left, word right, line end. In the header:
Undo, Redo, Delete line, Clipboard. While Select is on, every move extends the selection. Holding an arrow or Delete repeats;
Delete goes by words after a while. Holding Select picks the word.

**Tools.** Four across, icon over name, eight a page. While customizing, the pages are one list with a heading each. Any tool
can be dropped anywhere in the list or on the bar. The order is saved and backed up.

**Adjust.** Layouts stay on the strip. Reset and Done have labels. Number row, toolbar, key gap and the rest sit inside the
frame. The key height shows while it is dragged.

**Approaches for Tools:** (1) one list while customizing; (2) drag to the screen's edge to turn the page, slower and easy to
drop wrong. Picked 1. **For Edit:** Gboard exactly, or Gboard with Keyora's extras. Picked the extras.

**Not now:** new tools, more than five on the bar.
