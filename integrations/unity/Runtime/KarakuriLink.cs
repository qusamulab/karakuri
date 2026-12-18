using UnityEngine;
using System.Globalization;

namespace Qusamulab.Karakuri
{
    /// One link per game. Bind the permission methods to buttons on the debug screen.
    [DisallowMultipleComponent]
    public sealed class KarakuriLink : MonoBehaviour
    {
        private AndroidJavaObject bridge;

        void Awake()
        {
#if UNITY_ANDROID && !UNITY_EDITOR && DEVELOPMENT_BUILD
            bridge = new AndroidJavaObject("io.github.qusamulab.karakuri.EngineBridge");
#endif
        }

        public void Register(string id, string label, string kind, string initial, string category = "General")
            => bridge?.Call("register", id, label, kind, initial, category);

        public string Sync(string id, string current)
            => bridge?.Call<string>("sync", id, current) ?? current;

        public int SyncInt(string id, int current)
            => int.Parse(Sync(id, current.ToString(CultureInfo.InvariantCulture)), CultureInfo.InvariantCulture);

        public string LastError => bridge?.Call<string>("lastError") ?? "";

        public void AllowReadOnly() => Allow(false);
        public void AllowEdits() => Allow(true);

        void Allow(bool edits)
        {
            if (bridge == null) return;
            using (var unity = new AndroidJavaClass("com.unity3d.player.UnityPlayer"))
            using (var activity = unity.GetStatic<AndroidJavaObject>("currentActivity"))
                bridge.Call("allow", activity, edits);
        }

        public void Revoke() => bridge?.Call("revoke");
        void OnDestroy()
        {
            bridge?.Call("close");
            bridge?.Dispose();
            bridge = null;
        }
    }
}
