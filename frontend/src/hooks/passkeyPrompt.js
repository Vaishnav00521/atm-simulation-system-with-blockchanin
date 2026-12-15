// While the system's passkey window is open the page loses focus, though nobody has left it
let open = 0;

export const passkeyPromptOpen = () => open > 0;

export const duringPasskeyPrompt = async (prompt) => {
  open += 1;
  try {
    return await prompt();
  } finally {
    open -= 1;
  }
};
