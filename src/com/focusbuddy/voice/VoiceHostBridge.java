package com.focusbuddy.voice;

import java.awt.Frame;
import java.awt.Window;

/**
 * Bridge interface allowing the {@code com.focusbuddy.voice} module to interact
 * with the existing FocusBuddy application without depending on classes in the
 * default package.
 */
public interface VoiceHostBridge {

    /** Starts or resumes the Pomodoro timer. Must be safe to call from any thread. */
    void startPomodoro();

    /** Pauses/stops the Pomodoro timer. Must be safe to call from any thread. */
    void stopPomodoro();

    /** Returns whether the Pomodoro timer is currently running. */
    boolean isPomodoroRunning();

    /**
     * Updates the desktop cat companion's voice-related visual state and optional speech bubble.
     * Passing {@code null} for {@code bubbleText} clears the bubble.
     */
    void setCatVoiceState(VoiceState state, String bubbleText);

    /** Returns the floating desktop cat window used to anchor voice UI near the cat. */
    Window getCatWindow();

    /** Returns the main FocusBuddy frame to use as owner for modal dialogs. */
    Frame getOwnerFrame();

    /** Returns whether the desktop cat is currently configured to stay always on top. */
    boolean isCatAlwaysOnTop();
}
